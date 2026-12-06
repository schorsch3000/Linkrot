package cli

import (
	"net/url"
	"strings"
	"testing"

	"rsc.io/qr"
)

func TestPairingURLCarriesServerTokenAndName(t *testing.T) {
	link := pairingURL("https://files.example.com/sub", "lr_a-b_c", "phone")

	u, err := url.Parse(link)
	if err != nil || u.Scheme != "linkrot" || u.Host != "add" {
		t.Fatalf("%q: %v", link, err)
	}
	q := u.Query()
	if q.Get("server") != "https://files.example.com/sub" || q.Get("token") != "lr_a-b_c" || q.Get("name") != "phone" {
		t.Errorf("%v", q)
	}
}

// modules reads the dark modules back out of a drawing, the light ones drawn (plain) or the dark ones (ansi).
func modules(t *testing.T, drawing string, ansi bool) [][]bool {
	t.Helper()
	var rows [][]bool
	for line := range strings.SplitSeq(strings.TrimSuffix(drawing, "\n"), "\n") {
		if ansi {
			if !strings.HasPrefix(line, "\x1b[30;107m") || !strings.HasSuffix(line, "\x1b[0m") {
				t.Fatalf("line without black on white: %q", line)
			}
			line = strings.TrimSuffix(strings.TrimPrefix(line, "\x1b[30;107m"), "\x1b[0m")
		}
		var top, bottom []bool
		for _, r := range line {
			drawnTop, drawnBottom := r == '█' || r == '▀', r == '█' || r == '▄'
			top, bottom = append(top, drawnTop == ansi), append(bottom, drawnBottom == ansi)
		}
		rows = append(rows, top, bottom)
	}
	return rows
}

func TestRenderQRDrawsTheModulesOfTheCode(t *testing.T) {
	text := pairingURL("https://files.example.com", "lr_"+strings.Repeat("x", 43), "phone")
	code, err := qr.Encode(text, qr.M)
	if err != nil {
		t.Fatal(err)
	}
	size := code.Size + 2*qrQuiet
	for _, ansi := range []bool{false, true} {
		drawing, err := renderQR(text, ansi)
		if err != nil {
			t.Fatal(err)
		}
		rows := modules(t, drawing, ansi)
		if len(rows) < size || len(rows[0]) != size {
			t.Fatalf("ansi %v: %d rows of %d, want %d", ansi, len(rows), len(rows[0]), size)
		}
		for y := range size {
			for x := range size {
				want := x >= qrQuiet && y >= qrQuiet && x < size-qrQuiet && y < size-qrQuiet && code.Black(x-qrQuiet, y-qrQuiet)
				if rows[y][x] != want {
					t.Fatalf("ansi %v: module %d,%d is %v, want %v", ansi, x, y, rows[y][x], want)
				}
			}
		}
	}
}
