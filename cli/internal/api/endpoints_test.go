package api

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// recorded is one request as the server saw it.
type recorded struct {
	method, path, contentType, offset, auth string
	body                                    []byte
}

// newRecordingServer answers every request with status and body and remembers the requests.
func newRecordingServer(t *testing.T, status int, answer string) (*Client, *[]recorded) {
	t.Helper()
	var seen []recorded
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		seen = append(seen, recorded{r.Method, r.URL.EscapedPath(), r.Header.Get("Content-Type"), r.Header.Get("Upload-Offset"), r.Header.Get("Authorization"), body})
		w.WriteHeader(status)
		_, _ = io.WriteString(w, answer)
	}))
	t.Cleanup(srv.Close)
	return NewClient(srv.URL+"/", "lr_tok"), &seen
}

func TestCreateSendsTheJSONDocumentedInTheAPI(t *testing.T) {
	c, seen := newRecordingServer(t, 201, `{"id":"abcd","name":"a.txt","size":3,"status":"uploading","offset":0,"chunk_size":10}`)
	uses := 2

	f, err := c.Create(context.Background(), CreateRequest{Name: "a.txt", Size: 3, SHA256: "ab", RmAfter: "2d", Uses: &uses})

	if err != nil || f.ID != "abcd" {
		t.Fatalf("%+v, %v", f, err)
	}
	r := (*seen)[0]
	if r.method != "POST" || r.path != "/api/v1/files" || r.contentType != "application/json" || r.auth != "Bearer lr_tok" {
		t.Errorf("request %+v", r)
	}
	var sent map[string]any
	if err := json.Unmarshal(r.body, &sent); err != nil {
		t.Fatal(err)
	}
	if sent["name"] != "a.txt" || sent["size"] != float64(3) || sent["sha256"] != "ab" || sent["rm_after"] != "2d" || sent["uses"] != float64(2) {
		t.Errorf("body %s", r.body)
	}
}

func TestCreateOmitsOptionalMembers(t *testing.T) {
	c, seen := newRecordingServer(t, 201, `{}`)

	if _, err := c.Create(context.Background(), CreateRequest{Name: "a", SHA256: "ab"}); err != nil {
		t.Fatal(err)
	}
	if strings.Contains(string((*seen)[0].body), "rm_after") || strings.Contains(string((*seen)[0].body), "uses") {
		t.Errorf("body %s", (*seen)[0].body)
	}
}

func TestListDeleteCleanupHealthAndGet(t *testing.T) {
	ctx := context.Background()

	c, seen := newRecordingServer(t, 200, `{"files":[{"id":"a1","name":"x"},{"id":"b2","name":"y"}]}`)
	files, err := c.List(ctx)
	if err != nil || len(files) != 2 || files[1].ID != "b2" || (*seen)[0].path != "/api/v1/files" {
		t.Errorf("List: %+v, %v, %+v", files, err, *seen)
	}

	c, seen = newRecordingServer(t, 204, ``)
	if err := c.Delete(ctx, "a/b"); err != nil {
		t.Errorf("Delete: %v", err)
	}
	if r := (*seen)[0]; r.method != "DELETE" || r.path != "/api/v1/files/a%2Fb" {
		t.Errorf("Delete request %+v", r)
	}

	c, seen = newRecordingServer(t, 200, `{"ran":true,"rows_deleted":3,"files_deleted":2}`)
	res, err := c.Cleanup(ctx)
	if err != nil || !res.Ran || res.RowsDeleted != 3 || res.FilesDeleted != 2 || (*seen)[0].method != "POST" || (*seen)[0].path != "/api/v1/cleanup" {
		t.Errorf("Cleanup: %+v, %v", res, err)
	}

	c, seen = newRecordingServer(t, 200, `{"status":"warn","checks":[{"name":"disk","level":"warn","message":"low"}]}`)
	h, err := c.Health(ctx)
	if err != nil || h.Status != LevelWarn || len(h.Checks) != 1 || h.Checks[0].Name != "disk" || (*seen)[0].path != "/api/v1/health" {
		t.Errorf("Health: %+v, %v", h, err)
	}

	c, _ = newRecordingServer(t, 200, `{"id":"a1","name":"x","size":4,"status":"ready"}`)
	f, err := c.Get(ctx, "a1")
	if err != nil || f.Status != StatusReady {
		t.Errorf("Get: %+v, %v", f, err)
	}
}

func TestUploadChunkSendsOffsetContentTypeAndTrailingDigest(t *testing.T) {
	c, seen := newRecordingServer(t, 200, `{"offset":10}`)

	f, err := c.UploadChunk(context.Background(), "abcd", 20, strings.NewReader("0123456789-and-more"), 10)

	if err != nil || f.Offset != 10 {
		t.Fatalf("%+v, %v", f, err)
	}
	r := (*seen)[0]
	if r.method != "PATCH" || r.path != "/api/v1/files/abcd/content" || r.offset != "20" || r.contentType != "application/offset+octet-stream" {
		t.Errorf("request %+v", r)
	}
	if len(r.body) != 10+DigestLength || string(r.body[:10]) != "0123456789" {
		t.Errorf("body is the chunk plus its digest, got %d bytes", len(r.body))
	}
}

func TestUploadChunkOfAShortSourceIsReported(t *testing.T) {
	c, _ := newRecordingServer(t, 200, `{}`)

	_, err := c.UploadChunk(context.Background(), "abcd", 0, strings.NewReader("abc"), 10)

	if !errors.Is(err, ErrSourceChanged) {
		t.Fatalf("got %v", err)
	}
}

func TestAnswerThatIsNotJSONIsAnError(t *testing.T) {
	c, _ := newRecordingServer(t, 200, `<html>proxy error page</html>`)

	if _, err := c.List(context.Background()); err == nil || !strings.Contains(err.Error(), "unexpected answer from server") {
		t.Fatalf("got %v", err)
	}
}

func TestErrorAnswersCarryTheirCodeAndAreClassified(t *testing.T) {
	cases := []struct {
		status    int
		body      string
		code      string
		retryable bool
	}{
		{409, `{"error":{"code":"locked","message":"busy"}}`, CodeLocked, true},
		{429, `{"error":{"code":"rate_limited","message":"slow down"}}`, CodeRateLimited, true},
		{502, `bad gateway`, "", true},
		{507, `{"error":{"code":"insufficient_storage","message":"full"}}`, "insufficient_storage", false},
		{401, `{"error":{"code":"unauthorized","message":"no"}}`, CodeUnauthorized, false},
		{404, `{"error":{"code":"not_found","message":"gone"}}`, CodeNotFound, false},
	}
	for _, tc := range cases {
		c, _ := newRecordingServer(t, tc.status, tc.body)
		err := c.Delete(context.Background(), "x")
		var ae *Error
		if !errors.As(err, &ae) {
			t.Fatalf("%d: %v", tc.status, err)
		}
		if ae.Status != tc.status || ae.Code != tc.code || ae.Retryable() != tc.retryable {
			t.Errorf("%d: %+v retryable=%v", tc.status, ae, ae.Retryable())
		}
	}
}

func TestErrorMessages(t *testing.T) {
	if got := (&Error{Status: 502, Message: "Bad Gateway"}).Error(); got != "server answered HTTP 502: Bad Gateway" {
		t.Errorf("without a code: %q", got)
	}
	if got := (&Error{Status: 409, Code: CodeLocked, Message: "busy"}).Error(); got != "server: busy (locked)" {
		t.Errorf("with a code: %q", got)
	}
}

func TestCreateStreamAnnouncesNoSizeAndNoHash(t *testing.T) {
	c, seen := newRecordingServer(t, 201, `{"id":"abcd","status":"uploading","size":null,"sha256":null,"chunk_size":10}`)
	uses := 2

	f, err := c.CreateStream(context.Background(), CreateStreamRequest{Name: "stdin", RmAfter: "2d", Uses: &uses})

	if err != nil || f.ID != "abcd" || f.ChunkSize != 10 {
		t.Fatalf("%+v, %v", f, err)
	}
	r := (*seen)[0]
	if r.method != "POST" || r.path != "/api/v1/files" || r.contentType != "application/json" {
		t.Errorf("request %+v", r)
	}
	var sent map[string]any
	if err := json.Unmarshal(r.body, &sent); err != nil {
		t.Fatal(err)
	}
	if _, has := sent["size"]; has || sent["sha256"] != nil || sent["stream"] != true || sent["name"] != "stdin" || sent["rm_after"] != "2d" || sent["uses"] != float64(2) {
		t.Errorf("body %s", r.body)
	}
}

func TestSealSendsSizeAndHash(t *testing.T) {
	c, seen := newRecordingServer(t, 200, `{"id":"ab/cd","status":"ready","url":"https://x/file/abcd/a"}`)

	f, err := c.Seal(context.Background(), "ab/cd", 31, "beef")

	if err != nil || f.Status != StatusReady {
		t.Fatalf("%+v, %v", f, err)
	}
	r := (*seen)[0]
	if r.method != "POST" || r.path != "/api/v1/files/ab%2Fcd/seal" || r.contentType != "application/json" || string(r.body) != `{"size":31,"sha256":"beef"}` {
		t.Errorf("request %+v body %s", r, r.body)
	}
}

func TestSealErrorsAreDecoded(t *testing.T) {
	c, _ := newRecordingServer(t, 409, `{"error":{"code":"offset_mismatch","message":"size differs","offset":10}}`)

	_, err := c.Seal(context.Background(), "abcd", 31, "beef")

	var ae *Error
	if !errors.As(err, &ae) || ae.Code != CodeOffsetMismatch || ae.Offset == nil || *ae.Offset != 10 {
		t.Fatalf("%v", err)
	}
}

func TestSettingsAreReadWithGetAndChangedWithPatch(t *testing.T) {
	c, seen := newRecordingServer(t, 200, `{"settings":{"show_title":false,"show_taglines":true}}`)

	got, err := c.Settings(context.Background())
	if err != nil || got["show_title"] || !got["show_taglines"] {
		t.Fatalf("%v, %v", got, err)
	}
	if _, err = c.UpdateSettings(context.Background(), map[string]bool{"show_title": false}); err != nil {
		t.Fatal(err)
	}
	get, patch := (*seen)[0], (*seen)[1]
	if get.method != "GET" || get.path != "/api/v1/settings" {
		t.Errorf("get %+v", get)
	}
	if patch.method != "PATCH" || patch.path != "/api/v1/settings" || patch.contentType != "application/json" || string(patch.body) != `{"show_title":false}` {
		t.Errorf("patch %+v %s", patch, patch.body)
	}
}

func TestCustomFilesUseGetPutAndDelete(t *testing.T) {
	c, seen := newRecordingServer(t, 200, `{"name":"taglines","customized":true,"lines":3}`)

	if res, err := c.PutCustom(context.Background(), "taglines", []byte("a\nb\nc\n")); err != nil || res.Lines != 3 {
		t.Fatalf("%+v, %v", res, err)
	}
	if err := c.ResetCustom(context.Background(), "taglines"); err != nil {
		t.Fatal(err)
	}
	if _, _, err := c.GetCustom(context.Background(), "taglines"); err != nil {
		t.Fatal(err)
	}
	put, del, get := (*seen)[0], (*seen)[1], (*seen)[2]
	if put.method != "PUT" || put.path != "/api/v1/custom/taglines" || put.contentType != "text/plain; charset=utf-8" || string(put.body) != "a\nb\nc\n" || put.auth != "Bearer lr_tok" {
		t.Errorf("put %+v", put)
	}
	if del.method != "DELETE" || del.path != "/api/v1/custom/taglines" || get.method != "GET" || get.path != "/api/v1/custom/taglines" {
		t.Errorf("delete %+v get %+v", del, get)
	}
}

func TestAuthCallsSendTheDocumentedJSONAndNoTokenWhenThereIsNone(t *testing.T) {
	c, seen := newRecordingServer(t, 202, `{"challenge":"ch","expires_in":600}`)
	c.Token = ""

	ch, err := c.AuthStart(context.Background(), "me@example.com")

	if err != nil || ch.Challenge != "ch" || ch.ExpiresIn != 600 {
		t.Fatalf("%+v, %v", ch, err)
	}
	r := (*seen)[0]
	if r.method != "POST" || r.path != "/api/v1/auth/start" || r.auth != "" || string(r.body) != `{"email":"me@example.com"}` {
		t.Errorf("request %+v, body %s", r, r.body)
	}

	c, seen = newRecordingServer(t, 200, `{"session":"lm_s","expires_in":600}`)
	c.Token = ""
	s, err := c.AuthVerify(context.Background(), "ch", "ABCD-EFGH")
	if err != nil || s.Session != "lm_s" {
		t.Fatalf("%+v, %v", s, err)
	}
	r = (*seen)[0]
	if r.path != "/api/v1/auth/verify" || string(r.body) != `{"challenge":"ch","code":"ABCD-EFGH"}` {
		t.Errorf("request %+v, body %s", r, r.body)
	}
}

func TestTokenCallsUseTheSessionAndEscapeTheName(t *testing.T) {
	c, seen := newRecordingServer(t, 200, `{"tokens":[{"name":"a","last_used_at":5},{"name":"b","last_used_at":null}]}`)
	c.Token = "lm_s"
	tokens, err := c.Tokens(context.Background())
	if err != nil || len(tokens) != 2 || *tokens[0].LastUsedAt != 5 || tokens[1].LastUsedAt != nil {
		t.Fatalf("%+v, %v", tokens, err)
	}
	if r := (*seen)[0]; r.method != "GET" || r.path != "/api/v1/tokens" || r.auth != "Bearer lm_s" {
		t.Errorf("request %+v", r)
	}

	c, seen = newRecordingServer(t, 201, `{"name":"a","token":"lr_secret"}`)
	if token, scope, err := c.CreateToken(context.Background(), "a", ""); err != nil || token != "lr_secret" || scope != ScopeFull {
		t.Fatalf("%q, %q, %v (a server without scopes makes full tokens)", token, scope, err)
	}
	if r := (*seen)[0]; r.method != "POST" || r.path != "/api/v1/tokens" || string(r.body) != `{"name":"a"}` {
		t.Errorf("request %+v, body %s", r, r.body)
	}

	c, seen = newRecordingServer(t, 201, `{"name":"a","scope":"files","token":"lr_secret"}`)
	if token, scope, err := c.CreateToken(context.Background(), "a", ScopeFiles); err != nil || token != "lr_secret" || scope != ScopeFiles {
		t.Fatalf("%q, %q, %v", token, scope, err)
	}
	if r := (*seen)[0]; string(r.body) != `{"name":"a","scope":"files"}` {
		t.Errorf("body %s", r.body)
	}

	c, seen = newRecordingServer(t, 204, ``)
	if err := c.DeleteToken(context.Background(), "a/b"); err != nil {
		t.Fatal(err)
	}
	if r := (*seen)[0]; r.method != "DELETE" || r.path != "/api/v1/tokens/a%2Fb" {
		t.Errorf("request %+v", r)
	}
}
