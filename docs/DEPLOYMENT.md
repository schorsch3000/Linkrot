# Deployment

Releases are published on GitHub (see [DEVELOPMENT.md](DEVELOPMENT.md#continuous-integration-and-releases)). Every release
has the server tarball, CLI archives for all usual platforms, the Android app (`linkrot-<version>.apk`, see
[ANDROID.md](ANDROID.md)) and a `SHA256SUMS` file.

## Server

With docker: [DOCKER.md](DOCKER.md); on shared hosting without a shell: [SHARED-HOSTING.md](SHARED-HOSTING.md). The rest of
this section is for a server of your own:

Requirements: nginx, php-fpm 8.4, [composer](https://getcomposer.org), and the PHP extensions `pdo_sqlite`,
`mbstring`, `ctype`, `iconv`, `xmlwriter` (the QR code of the download page; `composer install` checks all of them), and
`apcu`, recommended: without it the counters of failed logins are in a SQLite file per host
([SERVER.md](SERVER.md#rate-limiting)).

1. Download `linkrot-server-<version>.tar.gz` and verify it against `SHA256SUMS`, and, for provenance, with
   `gh attestation verify linkrot-server-<version>.tar.gz --repo schorsch3000/Linkrot` (see [Verifying a release](#verifying-a-release)).
2. Unpack it into the deploy root. It contains exactly `app/` and `htdocs/`:

   ```
   tar -xzf linkrot-server-<version>.tar.gz -C {deployroot}
   ```

3. Install the dependencies. The release has no `vendor/` folder, this step is part of the deployment:

   ```
   {deployroot}/app/install.sh
   ```

   It runs `composer install --no-dev --no-interaction --no-progress --prefer-dist --optimize-autoloader
   --classmap-authoritative` in `app/` (not with `--no-composer`, for a tree that has its dependencies already, like the
   container image). Because the class map is authoritative, run it again after every upgrade.
   Then, for every host of `app_data/global-config.php`, it

   - checks `app_data/<host>/config.php`: if the file is missing it prints a prominent notice with what to create (until
     then every request for that host is answered with "server misconfigured"), and if it exists it is loaded the way the
     server does, so mistakes show up at deploy time
   - creates the database or migrates it to the schema of this release (`app/bin/migrate`)
   - removes the cached HTML of the pages (`app/bin/pages-cache-clear`), because a new release may render the same
     Markdown differently; the Markdown stays and the pages are rendered again by the next request. If that fails (a
     folder that is not the php-fpm user's) it only says so

   Without `global-config.php` it says how to enroll the first host (step 4). The exit code is 0 for a missing config, and
   non-zero if the migration fails.

   Once the config is valid it also checks the installation end to end (`app/bin/check-install`), with a temporary
   token named `test-install-check`:

   - it asks the health endpoint, uploads a small file through `https://<host>`, opens its page and downloads it
   - it checks the headers of the download: `Content-Disposition: attachment`, `nosniff`, and `X-Rot`, which only arrives
     if the `/_files/` location of nginx passes it on (see [nginx.conf.example](nginx.conf.example)); a host that switched
     its taglines off with `lr config set taglines off` sends no `X-Rot`, and the check does not ask for it
   - it stores a draft page (`linkrot-install-check`), has it rendered and removes it, which needs `pages/` and the host
     folder to be writable for the php-fpm user
   - it runs the cleanup once, which needs its lock file in the same folder

   A failing step does not stop the others. The token, the file and the page are removed again, also when the check fails,
   and an old test token left by an interrupted run is replaced. A failed check makes `install.sh` exit with 1. Run it as
   the user php-fpm runs as, after nginx is configured. On a host that cannot reach its own public URL, use
   `install.sh --no-network-check`.

4. Enroll a host. `{deployroot}/app_data/` is never touched by a deployment, it and everything in it must belong to the
   user php-fpm runs as (run the script as that user). Every hostname the server answers to is a tenant (see
   [SERVER.md](SERVER.md#tenants)); repeat for each:

   ```
   {deployroot}/app/install.sh --add-host linkrot.example
   ```

   This lists the host in `app_data/global-config.php` (created if needed), creates `app_data/linkrot.example/files/`
   and the database, and tells you to create `app_data/linkrot.example/config.php`. `app/bin/hosts add linkrot.example
   --email me@example.com` does the same without the database, and also writes a default `config.php` (with the address
   for [tokens by mail](#mail-optional)); `app/bin/hosts rewrite` brings an existing `config.php` up to the options of the
   current release, see [SERVER.md](SERVER.md#tenants). See
   [SERVER.md](SERVER.md#configuration) for all options. Run `install.sh` again afterwards for the end-to-end check.

   ```php
   <?php
   return [
       'max_rm_after' => '1y',
   ];
   ```

   The file must start with `<?php` in the **first column**: spaces in front of it (easy to copy along from an indented
   example), a byte order mark or text after a closing `?>` are printed by PHP and would be sent in front of every answer,
   which corrupts text downloads such as `lr page get`. The server discards such output and logs it; `check-config` (and
   with it `install.sh`) reports it as an error.

   **nginx and php-fpm as different users:** php-fpm writes the files, but nginx opens them itself (`X-Accel-Redirect`). Every
   directory down to `app_data/<host>/files/` must be searchable for nginx's user (mode `x` for others, e.g. `chmod o+x`, or an ACL
   such as `setfacl -m u:www-data:x`), and the files must be readable. The server creates `files/` as `0711` and the data
   files as `0644` regardless of the umask. The symptom of a missing permission is a `403` on `/dl/...` and
   `open() ".../app_data/<host>/files/<id>" failed (13: Permission denied)` in nginx's error log; `namei -l <path to a file>` shows
   which directory is the problem.
5. Add the server block from [nginx.conf.example](nginx.conf.example) (`root` is `{deployroot}/htdocs`, the internal
   `/_files/` location points at `{deployroot}/app_data/`; PHP redirects to `/_files/<host>/files/<id>`). List every
   host in `server_name`, or use one block per host. Hosts that are not in `global-config.php` get `421`. Its `/assets/` location caches the stylesheet and the
   script of the pages forever; that is safe because a release names them after their content, so an upgrade brings new
   names. It also needs `try_files $uri /index.php$is_args$args;`: the stylesheet a host uploads with `lr custom put css`
   (`/assets/user.<hash>.css`) is not a file of the release, PHP serves it. Without that line the custom stylesheet answers
   404 and the pages link a stylesheet that is not there.
6. Create a token for every device (tokens belong to one host; `LINKROT_HOST` can be omitted with a single host), as the web user. The token is shown once:

   ```
   sudo -u www-data LINKROT_HOST=linkrot.example {deployroot}/app/bin/lr-auth get my-laptop
   ```

### Mail (optional)

Tokens by mail (`lr auth`, `lr token`, see [SERVER.md](SERVER.md#tokens-by-mail)) need three things: `mail.from` in
`app_data/global-config.php`, `email` in `config.php` of every host that wants it, and a working MTA for PHP's `mail()`
(`sendmail_path` in the php-fpm `php.ini`, e.g. `/usr/sbin/sendmail -t -i` with postfix, or msmtp). `install.sh` checks it
for you, once per sender: if `mail.from` is not verified yet it asks (on the terminal) for an address, mails a code to it
and asks for the code; the sender is then remembered in `app_data/mail-verified.json`, and a changed `mail.from` is
verified again. Without a terminal, or with an empty answer, it only says what to run: `app/bin/check-mail`. It never makes
the installation fail; `--no-mail-check` skips it. Try the real thing with
`lr auth --email <address>` and watch the php-fpm error log for `cannot mail the code`. Without `mail.from` the server
sends nothing and answers as usual.

### Timeouts

A chunk request (default 32 MiB) writes, reads back and `fsync`s one chunk; it does not depend on the file size.
Keep `fastcgi_read_timeout` (nginx, default 60s) and php-fpm's `request_terminate_timeout` above what a chunk needs on
your disk and uplink, and `client_body_timeout` (default 60s) above the slowest upload speed you want to support
for one chunk. A slow client times out one chunk and the CLI resumes from the offset the server reports.

### Verifying a release

`SHA256SUMS` only protects against corruption: it is uploaded next to the files it covers. Every file of a release
also has a signed build provenance attestation (GitHub artifact attestations, made by the release workflow with its
own identity), which says that exactly these bytes were built by `.github/workflows/release.yml` of this repository
from the tagged commit:

```
gh attestation verify linkrot_<version>_linux_amd64.tar.gz --repo schorsch3000/Linkrot
```

It checks the signature and the file's digest and fails for a file that was changed after the build.

### Upgrading

Replace `app/` and `htdocs/` (remove the old ones, unpack the new tarball, run `app/install.sh` again) and leave
`app_data/` alone. `install.sh` migrates the database schema; the server itself only checks the version and answers
`503 schema_outdated` until `install.sh` has run. A new release can also need a change of the nginx block: compare yours with
[nginx.conf.example](nginx.conf.example) after every upgrade. Restart php-fpm (or reload opcache)
afterwards; this also resets the failed-login counters in APCu.

## CLI

Download the archive for your platform, verify it against `SHA256SUMS`, unpack it and put the binary into your `PATH`:

```
tar -xzf linkrot_<version>_linux_amd64.tar.gz
install -m 0755 linkrot ~/.local/bin/linkrot
ln -s linkrot ~/.local/bin/lr          # optional short name, help and completion use the name it is called as

linkrot config --server https://linkrot.example
linkrot config --token                 # asks for the token from lr-auth, the input is hidden
```

Shell completion for bash, zsh and fish, including the live completion of your file ids: how to load it for each shell
is in [CLI.md](CLI.md#completion-bashzshfish). For example, in bash: `source <(lr completion bash)`.
