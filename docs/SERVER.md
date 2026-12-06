# Server

PHP 8.4 and SQLite, served by nginx + php-fpm. No framework: a small PSR-4 router and handlers. Runtime
dependencies are PHP extensions only (all of them declared in `composer.json` under `require`, e.g.
`ext-pdo_sqlite`, `ext-hash`; `ext-apcu` is suggested, see [Rate limiting](#rate-limiting)).

There is no user management. The server consists of

- public URLs: the about page `/`, the download pages and downloads (`/file/...`, `/dl/...`), the static pages of a host
  (`/page/<name>`) and its stylesheet (`/assets/user.<hash>.css`)
- a token-guarded HTTP API under `/api/v1` (see [API.md](API.md)), which also changes the look of the public pages
  per host ([Appearance](#appearance))
- the CLI script `lr-auth` to manage tokens

## Deployment layout

```
{deployroot}/htdocs   public folder served by nginx; `try_files` sends everything that is not there to /index.php
{deployroot}/app          all code
{deployroot}/app_data     application data, never touched by deployments
```

`app_data` contains the list of hosts and one folder per host (a tenant):

```
app_data/global-config.php          the hosts this installation answers for
app_data/<host>/config.php           configuration of that host, merged over the defaults in code
app_data/<host>/linkrot.sqlite       its database (WAL mode, busy_timeout set)
app_data/<host>/files/<id>           its uploaded files, named by id only
app_data/<host>/cleanup.lock         lock file for its cleanup
app_data/<host>/custom/              what the host replaced through the API (only exists after an upload):
                                     taglines.txt, headerlines.txt, user.<hash>.css, css.json (which stylesheet is
                                     current, which ones were retired when), css.lock
app_data/<host>/pages/               its static pages (only exists after an upload): <name>.md (the original), <name>.html
                                     (rendered body), index.json (title, link, order, ... of all), pages.lock
```

### Tenants

One installation serves any number of hostnames (subdomains of one domain or completely different domains). Every
host is a tenant of its own: own configuration, tokens, files, cleanup and failed-login counters. Nothing is shared
but the code.

`app_data/global-config.php` lists the allowed hosts, lower case, without port:

```php
<?php
return [
    'hosts' => [
        'files.example.com',
        'share.example.org',
    ],
    // optional: the sender of the mails (codes for tokens by mail, see Authentication)
    'mail' => ['from' => 'linkrot@example.com'],
    // or with a name that mail programs show: 'from' => 'Linkrot <linkrot@example.com>'
    // optional: 'delete' instead of 'wal' for the journal of the databases (network file systems)
    'sqlite_journal' => 'wal',
];
```

`sqlite_journal` is the journal of the databases: `wal` (the default; readers never wait for a writer) or `delete`, the
classic rollback journal. WAL needs shared memory next to the database file, which a network file system (NFS, as on
many shared hosting servers) cannot provide reliably: there the databases can break, and `delete` is the safe choice.
`app/bin/migrate` (and with it `install.sh`) switches existing databases when the value changes.

`mail.from` is a plain address, or a name and an address in angle brackets. The name may not contain quotes, angle
brackets, backslashes or control characters (it is put into the `From` header as it is, so there is nothing to escape),
non-ASCII names are encoded for the header. Anything else, such as a list of addresses, is refused when the file is read.

The `Host` header of a request is normalized (lower case, port and trailing dot removed) and must equal an entry of the
list. Any other host, including a malformed one, is answered with `421 Misdirected Request` before anything under
`app_data` is touched; the header never reaches a path unchecked. A listed host whose folder or `config.php` is
missing is answered with "server misconfigured". `app/bin/hosts` manages them (below), `install.sh --add-host <host>`
enrolls a new host.

`app/bin/hosts` (run as the web user, like `lr-auth`):

```
hosts                                  list the hosts
hosts add <host> [--email <address>]   enroll a host: global-config.php, app_data/<host>/ and files/, a default config.php
hosts rewrite [<host>]                 write config.php again, for one host or all
```

`add` leaves an existing `config.php` alone, unless `--email` is given: that sets (or changes) the address and keeps the
other values. `rewrite` reads the config, checks it as the server would, and writes a fresh file: every value that is set,
plus every other option with its current default, commented out. The old file is kept as `config.php.bak`; a config that is
not valid is not touched. These files are generated: they start with a loud banner, and **comments, notes, layout and the
commented defaults are not kept** by the next `rewrite`, only lines that set a value.

The command line tools (`lr-auth`, `check-config`, `check-install`, `check-mail`, `migrate`, `pages-cache-clear`) work on the host named in
`LINKROT_HOST`. It can be omitted if exactly one host is configured; `migrate` and `pages-cache-clear` without it work on every host.

All folders are owned by the user nginx and php-fpm run as. `lr-auth` is run as that same user, so
no special permission handling is needed.

Uploaded files are never in `htdocs`. nginx has an `internal` location mapped to `app_data/`; PHP
authorises the request and answers with `X-Accel-Redirect: /_files/<host>/files/<id>`. See [nginx.conf.example](nginx.conf.example).

## Identifiers

The public id of a file is also its primary key and is used by the CLI for `rm`, `set`, `down` and `info`.

- 16 characters, generated with the CSPRNG (`random_int` per character, no modulo bias)
- characters 1-4 come from the **lowercase set** (32 characters: digits `2-9` plus `a-z` without `l` and `o`),
  which makes typing and shell completion of the start of an id easier
- characters 5-16 come from the **full set** (56 characters: digits `2-9`, `a-z` and `A-Z`, without `1 0 l o I O`)
- about 90 bits of entropy; collisions are handled by the unique index plus retry
- ids are case sensitive; the column uses `BINARY` collation and nginx must not lowercase paths
- an id is only accepted as exactly 16 characters of the right alphabets; anything else is `404` without a DB lookup

The id is the secret. A file in state `uploading` is not reachable under `/file` or `/dl`.

## Data model

All times are UTC unix seconds.

`files`

| column | meaning |
| --- | --- |
| `id` | public id, primary key |
| `name` | display / download filename (sanitised, see below) |
| `size` | declared size in bytes; null for a streaming upload until it is sealed |
| `sha256` | declared sha256 (hex), unique index; null for a streaming upload until it is sealed (the unique index allows any number of nulls) |
| `status` | `uploading` or `ready` |
| `upload_offset` | number of verified bytes received (authoritative; the API calls it `offset`) |
| `created_at` | row created |
| `updated_at` | last chunk or metadata activity |
| `completed_at` | upload completed, null while uploading |
| `rm_after` | requested lifetime in seconds (already capped) |
| `expires_at` | `completed_at + rm_after`, null while uploading |
| `uses_left` | remaining downloads, null = unlimited |
| `last_use_at` | when the last use was counted, null before the first; a resume is free for a while after it, and the cleanup waits after the last use |

`tokens`

| column | meaning |
| --- | --- |
| `name` | unique, `^[a-z-]+$`, max 32 characters; usually the device name |
| `hash` | sha256 of the token; the token itself is never stored |
| `created_at`, `last_used_at` | `last_used_at` is updated at most once per hour to avoid a write per request |
| `scope` | `full` (everything an API token can do) or `files` (see [Scopes](#scopes)) |

`meta`: key/value, holds the settings of the host (`setting.<name>` with `1` or `0`, one row per setting that was ever
changed, see [Appearance](#appearance)), `last_cleanup` (the last run that finished, drives the interval), `last_cleanup_ok` (the last run
that finished without any error) and `last_cleanup_error` (JSON with time and message of the last failed run or run that
could not remove a file; the next clean run drops it). The health endpoint reports them ([API.md](API.md)).

### Filename handling

- the user supplied name is never used on disk, files are stored as `app_data/<host>/files/<id>`
- the name is reduced to a base name, control characters, path separators and NUL are stripped, length limited,
  empty names are rejected
- `Content-Disposition` carries an ASCII fallback `filename=` plus RFC 5987 `filename*=UTF-8''...`
- in URLs the name is `rawurlencode`d, in HTML it is escaped

## Upload

Details of the HTTP protocol are in [API.md](API.md). Server side behaviour:

1. **Create.** The client sends name, size, sha256 and optional `rm_after` / `uses`. The server
   - rejects files over `max_file_size`, files that would take the host over its `quota` (`507 quota_exceeded`) and files for which `disk_free_space` is insufficient
   - looks up the sha256. Expired-but-uncleaned matches are deleted first. A live match with status `uploading`
     is a **resume**: same id, current offset, metadata updated from the new request. A live match with status
     `ready` is **refused** with `409 duplicate` carrying the id and URL of the existing file
   - otherwise creates the row (`uploading`) and the data file, sized with `ftruncate` (sparse). Only stdlib
     functionality is used; there is no `fallocate`. The `disk_free_space` check at create is the early warning,
     and a write failure mid-upload answers `507` and leaves the upload resumable
2. **Chunks are strictly sequential.** Every chunk is `chunk_size` bytes except the last one. The request body is
   `chunk bytes || sha256(chunk bytes)` (32 raw bytes), so a client can hash while it streams and just append the
   digest at the end. There is no per-chunk hash header and no trailer, because trailers do not reach php-fpm.
3. nginx buffers the request body (`fastcgi_request_buffering on`), so **no PHP is running while the bytes are on
   the wire**. The PHP request is short.
4. In PHP, for a chunk request:
   - take `flock(LOCK_EX | LOCK_NB)` on the data file; if busy answer `409 locked` (`Retry-After: 1`). `flock` is
     released automatically when the process dies, so no lease/timeout logic is needed
   - inside the lock check that `Upload-Offset` equals the DB offset, otherwise `409 offset_mismatch` with the
     current offset
   - `fseek` to the offset, `stream_copy_to_stream(php://input, $file, $length)` so no data is handled in PHP
     userland, then `fread(php://input, 32)` for the trailing digest
   - read the freshly written region back in 1 MiB blocks (page cache is hot) and feed each block to two hashes: the
     chunk's, compared with the digest, and the running sha256 of the whole file. On mismatch the DB offset is **not** advanced; the garbage beyond the committed offset is overwritten
     by the retry and `422 chunk_hash_mismatch` is returned
   - `fflush` + `fsync`, then advance `offset` and `updated_at` in one statement together with the running hash
     (`files.hash_state`, a serialized `HashContext`), so state and offset can never disagree. If the state is missing
     or unusable (for example after a manual edit) it is rebuilt once from the bytes before the
     offset
5. **Completion.** The running hash is finished with the last chunk and compared against the declared sha256, the
   file is not read again, so the last request is as short as any other. Match: status `ready`, `completed_at` and `expires_at` set, response carries the URL. Mismatch: file and
   row are deleted and `422 file_hash_mismatch` is returned, the client has to start over.

6. **Streaming uploads** (`stream: true`, see [API.md](API.md#streaming-uploads)) differ in three places. Create inserts the row
   with null `size` and `sha256` and an empty data file, without any lookup by hash (so also without resume or
   duplicate check). Chunks are written exactly like above, the data file just grows, but no chunk completes the upload
   and `max_file_size` is checked per chunk. The **seal** takes the same lock as a chunk, requires the size to equal the
   offset, finishes the running hash (rebuilt from the file if the stored state is unusable) and compares it with the
   given sha256, trims the data file to the size (bytes of a rejected chunk may lie behind the offset), and only then
   looks for a duplicate: a ready file with the same sha256 wins and the stream is deleted, an incomplete upload of the
   same bytes is deleted, a stale one is cleaned up. Abandoned streams are removed by the cleanup like other uploads
   (`upload_timeout` after the last chunk).

PHP limits are irrelevant because the body is read raw from `php://input` (no multipart) and chunks are small
(1-100 MB range, default 32 MiB; small chunks are for web servers that limit the request body, as on shared hosting). nginx `client_max_body_size` must be at least `chunk_size + 32` plus margin.

## Download

- `GET /`: unless pages of the host replace it (see Static pages), a small page about linkrot itself, in the style of the download pages: what it is, three steps, and a button
  to the project on GitHub. Static text only: no script, no commands and nothing about the files or the configuration of
  the instance. With `show_startpage` off it is an empty page (`200`, empty body). Never cached (`Cache-Control:
  no-store`), so a changed setting is visible at once.
- `GET /file/{id}/{name}`: simple page with filename, size, a download button and a QR button (needs the script) that opens a modal with the QR code of the page itself, generated on the server as inline SVG with `bacon/bacon-qr-code`, and a "From a terminal" section with the `linkrot down` command, the curl command and the SHA-256 (each with a copy button; each line and, without any line, the whole section can be switched off, see [Appearance](#appearance)). No expiry shown. The icon and its colour follow
  the extension of the name (`FileKind`): image, video, subtitles, audio, archive, secret (`age`, `gpg`, `pem`, ...), code,
  document, sheet, slides, e-book, disk, program, 3D mesh (`stl`, `3mf`, `obj`, ...), CAD (`step`, `dxf`, ...), G-code
  (`gcode`, `bgcode`), database, map, font, C64 and other retro machines, and a plain page for everything else. Related
  kinds share a colour (the office formats are blue, 3D and printing magenta) and differ by their drawing; the exact
  extension is shown next to the size. If `{name}` does
  not match the stored name, answer `302` to the canonical URL. Everything is HTML-escaped and the page is served
  with a strict CSP (`default-src 'none'; img-src 'self'; style-src 'self'; style-src-attr 'unsafe-inline'; script-src 'self'`:
  stylesheet and script come from this origin only, `htdocs/assets/page.css` and `page.js`, there is no inline script and
  no inline style element; the style attribute is allowed for the icon colour only; the custom stylesheet of a host is
  also from this origin, so the policy needs no change). A release build renames the assets
  after their content (`page.<hash>.css`, mapping in `app/assets.php`, `scripts/build-assets.sh`), so nginx can cache
  them forever, see [nginx.conf.example](nginx.conf.example). Viewing the page never consumes a use, so
  chat link previews are harmless.
- `GET /dl/{id}/{name}`: the actual download. The name segment is not checked (the stored name is always used in
  the headers). Headers: `Content-Disposition: attachment` (always enforced), `Content-Type:
  application/octet-stream`, `X-Content-Type-Options: nosniff`, `Cache-Control: private, no-store`, and
  `X-Accel-Redirect: /_files/<host>/files/<id>`. nginx adds `Content-Length` and handles `Range`.
  There is also `X-Rot: <line>`, a tagline in the shape of header parameters (`ripe; mold=low; ...`).
  A file always gets the same line, from the built-in list or from the `headerlines` file of the host; with
  `show_taglines` off there is no `X-Rot` header at all. nginx drops it unless the `/_files/` location passes it on with
  `add_header X-Rot $upstream_http_x_rot always;` (in [nginx.conf.example](nginx.conf.example)); without that line
  the header is just missing.
- A file is only served if it is `ready`, not past `expires_at` and not exhausted. A file that is past its time
  is treated as **not found** at once, for everybody, but it is not deleted by that request: the physical deletion is left
  to the cleanup, `orphan_row_timeout` (default 1h) after the expiry, like for an exhausted file below. PHP answers a
  download with `X-Accel-Redirect` and nginx opens the file a moment later; a request that arrives after the expiry must
  not unlink the file under the download that was authorized just before it.
- **Uses.** `--uses` is a convenience limit, **not a security feature** and not access control. A `GET` takes a use; `HEAD` and the `/file`
  page do not. The decrement is one atomic statement (`UPDATE ... SET uses_left = uses_left - 1 WHERE
  uses_left > 0`), so concurrent downloads cannot exceed the limit, and it notes the time in `last_use_at`.
  The continuation of an interrupted download is free: a single range that starts after byte 0 (`bytes=N-` or
  `bytes=N-M`, the unit in any case, as nginx accepts it) does not take a use as long as a use was counted less than `orphan_row_timeout` ago (default 1h).
  Every other kind of range request (`bytes=0-`, several ranges, blanks, other units) and a range outside the window
  take a use like a plain `GET`, and so does a range on a file that was never downloaded. When `uses_left` reaches 0
  the file is not found for all following requests, except for such a continuation inside the window; the
  physical deletion is left to the cleanup, which removes it once `orphan_row_timeout` has passed since the last
  use. Neither a later request nor a cleanup run right after the last use unlinks the file, because that could
  break the download that just consumed it before nginx has opened the file.
- Config switch `download_mode`, who sends the bytes once PHP has said yes:
  - `xaccel` (default): nginx, through `X-Accel-Redirect` to its internal `/_files/` location.
  - `xsendfile`: Apache with mod_xsendfile (`X-Sendfile` with the path of the file); the host must allow the data
    folder (`XSendFilePath`).
  - `litespeed`: LiteSpeed (`X-LiteSpeed-Location` with the URI of the file), so the data must be below the document
    root and must not be reachable directly; otherwise the download answers `500` and logs why.
  - `php`: PHP streams the file itself in blocks of 1 MiB, with single ranges (`206`, `416`; several ranges get the
    whole file) and no time limit, and stops when the client is gone. For shared hosting without any of the above, and
    for development with `php -S`. The front controller closes all output buffers first, so the file never ends up in
    memory.

  The setup of the shared hosting archive finds out which of them works ([SHARED-HOSTING.md](SHARED-HOSTING.md)).

## Appearance

What a host can change about its public pages, through the API (`lr config`, `lr custom`; details and limits in
[API.md](API.md)). Nothing here is in `config.php`, because the users of a host change it, not the operator.

**Settings** are six booleans, all `true` until changed: `show_taglines`, `show_startpage`, `show_title`,
`show_linkrot_line`, `show_curl_line`, `show_hash_line`. They are rows `setting.<name>` in the `meta` table of the host
(`app/src/Settings.php`, `SettingsStore.php`) and are read on every page request.
`show_taglines` covers the footer of every page and the `X-Rot` header; `show_title` the headline with the logo on
every page; `show_startpage` the page at `/`; the three line settings the commands of the download page, which loses its
whole "From a terminal" section when all three are off.

**Custom files** are `taglines` (footer lines, one per line), `headerlines` (the `X-Rot` lines) and `css`, in
`app_data/<host>/custom/`:

- the built-in version is only served, never written: `GET` returns the built-in lines (or, for `css`, a starter file
  with the color variables) as long as nothing was uploaded, so a release that adds taglines reaches every host that
  did not replace them. A reset deletes the file
- an upload is validated (UTF-8, control characters, line and byte limits; header lines must be printable ASCII because
  they become a header value) and replaces the file atomically (temp file and rename). A refused upload changes nothing
- the taglines and header lines of a host replace the built-in ones completely; a file picks its line by
  `crc32(id) % count`, so it keeps its line as long as the list does not change. With `show_taglines` off neither is used
- the stylesheet is linked after the built-in one: `<link rel="stylesheet" href="/assets/user.<hash>.css">`, the hash
  being the first 16 hex characters of the sha256 of the content. `GET /assets/user.<hash>.css` is public and served by PHP
  from the host's folder with `Cache-Control: public, max-age=31536000, immutable` (nginx hands names it has no file for
  to `index.php`, see [nginx.conf.example](nginx.conf.example)). A host can only reach its own files, and only names
  matching `user.<16 hex>.css`
- a replaced or reset stylesheet is retired (`custom/css.json`: current hash, retired hashes with the time), not
  deleted: pages that were loaded a moment ago still ask for it. At most 5 are kept; the cleanup removes the others
  after 24 hours. Changes of that file are serialized with `custom/css.lock`

### Static pages

A host can upload Markdown pages (`lr page`, [API.md](API.md#get-pages-getputdelete-pagesname-get-page-template---static-pages)),
mainly for an imprint. Every published page is linked in the footer of every page of the host (`<nav class="pages">`,
sorted by `order`, then link text); the empty start page of `show_startpage` off is not a page and has no footer.

- **Upload.** `PageStore::put` checks the size, UTF-8 and the slug, parses the head (`Frontmatter`: `title`, `link`,
  `order`, `published`, `lang`; a deliberately tiny format, not YAML), and renders the Markdown with `league/commonmark`
  (`PageRenderer`) once. It writes `<name>.html`, then `<name>.md` (the upload, byte for byte: `get` returns it
  unchanged), then `index.json`, under `pages/pages.lock`; files are written atomically (temp file and rename).
- **Strict.** The renderer refuses what it would otherwise have to guess about: raw HTML (also stripped by the library as
  a second line of defense), links with a scheme other than https, http, mailto and tel, images other than https,
  `data:image/png|gif|jpeg|webp;base64` and paths on the server, and `//host` URLs. A destination is judged as a browser
  could come to read it (percent-decoded, leading control characters and spaces dropped, tab and line breaks removed), so
  `java&#9;script:` or `&#1;javascript:` are refused as well, and so is any control character in a URL. The error names the
  line. Nesting is
  limited. External links get `rel="nofollow noopener noreferrer"`, images `loading="lazy"` and `referrerpolicy="no-referrer"`,
  headings move down one level. Tables, strikethrough and autolinks are on.
- **Serving.** A request only reads `index.json` (for the footer) and the `.html` of the page, never the Markdown, and does
  no Markdown work. `/page/<name>` is a normal page of the site (the custom stylesheet and taglines apply), with the
  `custompage` and `custompage_<name>` classes on `<body>`, and with the CSP of the other pages except `img-src 'self'
  https: data:`. The `ETag` is a hash of the whole page, because the footer links and the look of the host are part of it.
  A draft and an unknown name are the same 404.
- **Cache is disposable.** `.md` is the truth. If `index.json` is missing or damaged, or was made by an older
  `PageRenderer::VERSION` (raised whenever the output for the same Markdown can change, for example with a library update),
  the next request renders every page again from its `.md`. A page the stricter rules no longer accept stays downloadable
  and listed, as a draft. Public routes never fail or wait because of the cache: the first request makes it, a request
  that finds the lock taken (another process is making it) or the directory not writable renders in memory for itself
  and logs the reason (`linkrot pages: the cache cannot be made...`), so downloads keep working; only an upload (`PUT`)
  that cannot be stored fails, with a `500`. If the logs keep saying it, fix the permissions of `pages/`: every request
  then pays for rendering. `install.sh` removes the cache of every host (`app/bin/pages-cache-clear`) so that a new release starts clean.
- **Start page.** A published page with `replaces_startpage: true` (a fifth key of the head, a boolean) is not a footer
  link (`PageStore::footer()` leaves it out) but one of `PageStore::startpage()`: `/` shows these pages, if there are any
  and `show_startpage` is on, instead of the about page, in the order of the footer, in one card split by `<hr>`
  (`Page::startpage`), with the CSP of the pages. They stay reachable at `/page/<name>`. With no such page, or none that is
  published, `/` shows the about page, and with the start page off it is empty.
- **Limits.** 20 pages, 64 KB each, title 100 and link text 40 characters.

## Cleanup

There is no cronjob. Any request may run the cleanup **after** the response has been sent
(`fastcgi_finish_request`), when `now - last_cleanup > cleanup_interval` (default 8h). It can also be triggered by
`linkrot cleanup` (`POST /api/v1/cleanup`, ignores the interval).

Locking: `flock(LOCK_EX | LOCK_NB)` on `app_data/<host>/cleanup.lock`. If somebody else holds it, skip. After taking the
lock, re-check `last_cleanup` so a second request does not repeat the work.

Cleanup does three steps in this order:

1. **Database first, one quick transaction.** Delete rows that are
   - `ready` and past `expires_at` for more than `orphan_row_timeout` (default 1h), or with `uses_left = 0` and the last use
     longer ago than that
   - without a data file and older than `orphan_row_timeout` (default 1h)

   Then, one by one, the **stale uploads**: `uploading` with `updated_at` older than `upload_timeout` (default 1d). A chunk
   or seal that is writing holds the `flock` of the data file, and removing the file under it would let it write into
   nothing, so the cleanup takes that lock first (`LOCK_NB`): a locked upload is left for the next run. With the lock held
   the row is checked again, because a resume (a create request for the same file refreshes `updated_at`) may have touched
   it since it was listed, and then row and file are removed together. A resume or a chunk that still loses the race finds
   its `UPDATE` changing no row: a resume starts a new upload (`201`), a chunk gets `404`, neither claims success for an
   upload that is gone.
2. **Then files.** Delete every file in `app_data/<host>/files/` that is unknown to the database. Files younger than a short
   grace period are skipped so an upload that is just being created is never touched. Data files of the rows removed
   in step 1 are removed as part of this.
3. **Retired stylesheets.** A replaced or reset custom stylesheet (`custom/user.<hash>.css`, see
   [API.md](API.md#getputdelete-customname---files-that-replace-the-built-in-look)) is retired, not deleted, because a
   page that was loaded a moment ago still links it. This step removes the ones retired more than 24 hours ago.

Finally `last_cleanup` is written (and `last_cleanup_ok` if every file that had to go is gone, otherwise
`last_cleanup_error`) and a one-line result (counts, failures) is logged.

An expired or used-up file is not found at once; only its deletion waits for the cleanup (see Download). The one place
that does not wait: a new upload of the same bytes (the same sha256) replaces the dead row and file of the old one right
away, because the sha256 is unique.

## Authentication

- API requests carry `Authorization: Bearer <token>`. Everything under `/api/v1` requires it; the public URLs do not:
  `/`, `/file/`, `/dl/`, `/page/` and the stylesheet of a host (`/assets/user.<hash>.css`).
- Tokens are 32 random bytes, encoded as `lr_` + base64url. The server stores only `sha256(token)` and looks the
  token up by hash, so there is nothing to compare in a timing-sensitive way.
- `last_used_at` is bumped at most once per hour.

### Scopes

Every token has a scope. `full` may use every API route. `files` is for devices that get lost more easily than a laptop,
a phone above all: it may upload, list, change and delete files and ask `/health` and `/limits`, and nothing else. The
settings, the custom files, the pages and `POST /cleanup` answer it `403 forbidden_scope`. Whoever finds the phone can
delete your files until you revoke its token, but cannot change what your host looks like. A `403` for the scope does
not count as a failed attempt for the rate limit: the token is valid, it is no guess.

Tokens that existed before scopes keep `full`; so does every token that is created without a scope.

### `lr-auth`

PHP CLI script (`server/app/bin/lr-auth`), run as the web user:

```
lr-auth get <name> [--scope full|files]
                     create a token for <name>, print it once to stdout (names are unique, ^[a-z-]+$);
                     the scope is full unless said otherwise
lr-auth del <name>   delete the token of <name>; it can no longer be used
lr-auth ls           list tokens: name, scope and last used date only
```

Only a hash of a token is stored, so the raw token cannot be shown again and `del` takes the name.

### Tokens by mail

A host can let its owner make and revoke tokens without shell access. The trust anchor is the mailbox: `email` in
`config.php` of the host (one address) and `mail.from` in `global-config.php`. Without either the feature is off, the
answers stay the same, and nothing is sent. Mail goes out through PHP's `mail()`, so the server needs a working
`sendmail_path` (postfix, msmtp, ...); the MTA is the queue, the application has none.

1. `POST /api/v1/auth/start` with an address. The answer is `202` with a challenge id **for every address**, and it
   always takes 5 seconds: the mail is sent inside that time, the rest is waited out, so neither the body nor the timing
   tells whether the address is the owner's. Only the right address gets a mail, with a code of 8 characters.
2. `POST /api/v1/auth/verify` with the challenge id and the code. The code lives 10 minutes, works once, only together
   with its own challenge id, and gets 5 guesses. Only a hash of it is stored. Wrong, used, expired and unknown look
   alike (`401 invalid_code`).
3. The answer is a **management session** (`lm_...`, 10 minutes from the start, no matter how busy). It can create, list
   and revoke tokens under `/api/v1/tokens`, and nothing else; an API token cannot manage tokens, and a session cannot
   touch files. A new session needs a new code.

Created tokens are ordinary tokens, with the same rights as one from `lr-auth`, in the scope that was asked for. Every create and revoke is mailed to the
owner. A host holds at most 50 tokens.

Limits: per client address, the same limiter as for failed logins (own counters), counting every `start` and every wrong
code. Per host, the server mails at most one code per 30 seconds and 6 per hour; a request over that is answered like any
other and nothing is sent. That caps what anybody can do to the inbox, and it means somebody who keeps asking can use up
the owner's codes for a while: `lr-auth` on the server is not affected. A mail that cannot be sent is logged
(`mail() refused`), not reported to the client.

What this does not protect against: whoever reads the mailbox owns the tenant's tokens. Use an address with a second
factor, or a shared mailbox of the team.

## Rate limiting

nginx has a fixed `limit_req` which only protects against DoS. On top of that the application limits failed
authentication itself:

- storage is **APCu** (`apcu_inc` is atomic and shared between php-fpm workers); no database and no session files,
  because both come with locking. Without APCu (shared hosting) the counters are in `app_data/<host>/ratelimit.sqlite`,
  a database of their own, so that somebody hammering the server with wrong tokens never holds a lock of
  `linkrot.sqlite`. It waits at most 250 ms for a lock and fails open (the attempt is let through and logged): tokens have
  256 bits and every mailed code only a few guesses, the limiter is not what keeps them safe
- key `rl:` + `sha256(client ip)`; IPv6 addresses are reduced to their `/64` first; the address is `REMOTE_ADDR`
  (the operator configures nginx `real_ip` if there is a proxy)
- fixed window: default 10 failed attempts per 15 minutes, configurable, hard limit: further requests get
  `429` with `Retry-After`, valid tokens included, until the window ends
- counters are lost when php-fpm restarts, which is accepted

## Configuration

`app_data/<host>/config.php` returns an array which is merged over the defaults (`return [];` is valid). The public URL of a host, used for share links, is not configured: it is `https://<host>` with the host from `global-config.php`. Only `localhost` and `127.x` hosts get `http://` plus the port of the request (development). A leftover `base_url` key makes the config invalid. The file (and `global-config.php`) must start with `<?php` in the first column: anything PHP prints while loading it (leading spaces, a byte order mark, text after `?>`) is discarded and logged by the server and is an error for `check-config`. The settings and custom files that the users of a host change through the API are not in this file, see [Appearance](#appearance).

| key | default | meaning |
| --- | --- | --- |
| `chunk_size` | 32 MiB | must be within 1-100 MB |
| `max_file_size` | 0 (unlimited) | upper bound for a single file |
| `quota` | 0 (unlimited) | most data this host may hold at once, as a size: `100`, `100b`, `100kb`, `100mb`, `100gb`, `1tb` (decimal units, case does not matter) or an integer (bytes). Counts every live file and running upload (a sized upload with its full size from the start, a streaming one with what it has received); expired files the cleanup has not removed yet do not count. Uploads over it are refused with `507 quota_exceeded`. Concurrent creates can overshoot it by what they reserve in the same moment |
| `default_rm_after` | `1w` | lifetime if the client does not ask for one |
| `max_rm_after` | `1y` | **mandatory cap** for any requested lifetime; set it to e.g. `1000y` for practically none |
| `default_uses` | unlimited | download limit if the client does not ask for one |
| `cleanup_interval` | `8h` | minimum time between lazy cleanups |
| `upload_timeout` | `1d` | unfinished uploads without activity are removed |
| `orphan_row_timeout` | `1h` | grace period: rows without a data file are removed after it, expired and used-up files are deleted this long after the expiry or the last use, and the last download of a used-up file can still be resumed inside it |
| `rate_limit_attempts` / `rate_limit_window` | 10 / 15 min | failed-auth limiter; the requests for a code and the wrong codes are counted the same way, with counters of their own |
| `email` | none | the one address that may get a code to manage the tokens, see [Tokens by mail](#tokens-by-mail); needs `mail.from` in `global-config.php` |
| `download_mode` | `xaccel` | `xaccel` (nginx), `xsendfile` (Apache mod_xsendfile), `litespeed` or `php` (PHP sends the file), see [Download](#download) |

### Durations

Format `<n><unit>` with units `h`, `d`, `w`, `m`, `y`. `m` is **month**. Smallest unit is 1 hour, there are no minutes
or seconds. For calculation `d = 24h`, `w = 7d`, `m = 30d`, `y = 365d`. Requested values above `max_rm_after`
are rejected with `400`, not silently clamped.

## Limits and caveats

What the server does not promise, and where it behaves differently from what you might expect. The limits of the client
are in [CLI.md](CLI.md#limits-and-caveats).

- **`--uses` is a convenience limit, not access control.** It stops honest clients after n downloads. A `GET` takes a use;
  `HEAD` and the `/file` page do not; a resumed download (a single `Range` starting after byte 0) is free for
  `orphan_row_timeout` (default 1h) after a counted use, so someone who knows that can read a "one use" file in pieces
  inside that window. Anyone who has the link can download until it expires, and anyone with the link can copy the file.
  If a file must not be copied, encrypt it before you upload it.
- **The id in the link is the only secret on the public side.** There is no login for downloads, no password for links
  and no encryption of the content: the server sees what you upload.
- **Expired and used-up files stay on disk for a while.** A file that is over its time or whose last use is gone is not
  found any more, but it is only deleted by the cleanup once `orphan_row_timeout` has passed since the expiry or that use, so that a download that is still being opened is not
  broken. Its last download can be resumed inside that window.
- **The cleanup is lazy.** There is no scheduler: it runs after a response when it is due. A server without traffic does
  not clean up (expired files are still not found, they just are not deleted yet). If the lock file of the cleanup cannot
  be opened, nothing is cleaned up, which is logged, shown by `GET /health` and answered by `POST /cleanup` with
  `500 cleanup_lock`; `install.sh` checks for this.
- **One SQLite file per host, one writer at a time.** There is no clustering. Writers wait for each other up to 5
  seconds; after that the request is answered `503 busy` with a `Retry-After`, which the CLI retries. Reads are never
  blocked (WAL mode). After an upgrade run `install.sh` first: a database with an older schema answers `503
  schema_outdated` until it is migrated.
- **The pages cache is only a cache.** If it cannot be made, public pages and downloads keep working: the request renders
  the pages in memory and logs why. That costs the rendering of up to 20 pages on every request until the permissions of
  `pages/` are fixed, so watch the log for `the cache cannot be made`. An upload of a page still fails (`500`) in that case.
- **A stylesheet can do very little, but not nothing.** It is accepted as it is (size and UTF-8 are checked, the content
  is not) and limited by the Content-Security-Policy of the pages: no scripts, no other stylesheets, no fonts, no
  connections, images from this origin only. On the pages that come from your Markdown the policy also allows `https:` and
  `data:` images, because the Markdown may embed them, so a stylesheet can make a visitor's browser request an image from
  another server there (a tracking pixel, or text of the page sent along in the address through attribute selectors; the
  text is your own public page). A stylesheet that cannot work under the policy (an `@import` from another host, a web font)
  is accepted and silently has no effect.
- **The smallest lifetime is one hour**, and expiry is checked when a file is asked for, not by a clock tick: an expired
  file is "not found" at once and deleted by the cleanup an hour later (`orphan_row_timeout`).
- **A new release can re-render your pages.** `install.sh` removes the cached HTML and the index of every host
  (`app/bin/pages-cache-clear`; your Markdown is never touched), so the next request renders every page again with the new
  release; the same happens when the renderer changes (`PageRenderer::VERSION`) without `install.sh` having run. A page that the stricter rules of a new release no longer
  accept stays listed and downloadable as a draft and is not shown.

## Security notes

- download is always `attachment` with `nosniff`; there is no content type guessing from user names
- ids are unguessable and are the only secret on public URLs
- rate limiting only counts failed authentication; guessing ids is mitigated by 90 bits of entropy and the nginx limit
- SQLite is used in WAL mode; all statements are prepared
- the data directory is outside of the document root
- the custom stylesheet is same-origin CSS from the token holder of the host. The page CSP (`default-src 'none'`,
  `style-src 'self'`) keeps it from loading anything from elsewhere, and a stylesheet cannot run script; it can change how
  the pages of that host look and, on Markdown pages where images from `https:` are allowed, make a browser request such an
  image (see the limits above)
