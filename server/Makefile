# Linkrot server
BIN      := app/vendor/bin
DATA_DIR ?= $(CURDIR)/app_data
PORT     ?= 8080
VERSION  ?= dev
DIST     := build/dist
TARBALL  := build/linkrot-server-$(VERSION).tar.gz
SHARED   := build/shared
ZIP      := build/linkrot-shared-$(VERSION).zip
MTIME    := $(shell git log -1 --format=%ct 2>/dev/null || echo 0)

.PHONY: install build dist dist-test shared shared-dist shared-test preview run test coverage lint audit repro fmt clean precommit

install:
	composer --working-dir=app install --no-interaction

# PHP needs no compilation. `build` assembles exactly what is deployed (htdocs + app, without vendor/):
# the target runs `composer install --no-dev` itself as part of the deployment. The files in htdocs/assets get
# content-hashed names (cache busting), see scripts/build-assets.sh. A release version (1.2.3) is written
# into the composer.json of the build; the default dev and the ci of the CI leave it alone.
build:
	rm -rf $(DIST)
	mkdir -p $(DIST)/app $(DIST)/htdocs
	cp -r app/src app/bin app/composer.lock app/install.sh $(DIST)/app/
	scripts/stamp-version.sh app/composer.json $(DIST)/app/composer.json $(VERSION)
	cp -r htdocs/. $(DIST)/htdocs/
	scripts/build-assets.sh $(DIST)/htdocs $(DIST)/app
	cp ../LICENSE $(DIST)/app/LICENSE

# Release tarball: two top-level folders, htdocs and app. Reproducible (sorted, fixed owner, mtime and permissions,
# so the umask of whoever builds does not matter).
dist: build
	tar --sort=name --owner=0 --group=0 --numeric-owner --mode='u+rw,go+rX,go-w' --mtime='@$(shell git log -1 --format=%ct 2>/dev/null || echo 0)' \
		-C $(DIST) -czf $(TARBALL) app htdocs
	@top="$$(tar -tzf $(TARBALL) | cut -d/ -f1 | sort -u | tr '\n' ' ')"; \
		test "$$top" = "app htdocs " || { echo "unexpected top-level entries: $$top"; exit 1; }
	@if tar -tzf $(TARBALL) | grep -qE '(^|/)(vendor|tests?|\.[a-z-]+\.(php|neon|xml|cache))(/|$$)'; then \
		echo "tarball contains files that do not belong into a release"; exit 1; fi
	@echo $(TARBALL)

# Unpacks the tarball like a deployment and runs app/install.sh (needs composer).
dist-test: dist
	scripts/dist-test.sh $(TARBALL)

# Shared hosting (no shell): what goes into the document root, the code with its dependencies in linkrot-app/, the
# setup page and the .htaccess files (shared/). docs/SHARED-HOSTING.md.
shared: build
	rm -rf $(SHARED)
	mkdir -p $(SHARED)/linkrot-app
	cp -r $(DIST)/htdocs/. $(SHARED)/
	cp -r $(DIST)/app/. $(SHARED)/linkrot-app/
	composer --working-dir=$(SHARED)/linkrot-app install --no-dev --no-interaction --no-progress --prefer-dist \
		--optimize-autoloader --classmap-authoritative --quiet
	cp shared/setup.php $(SHARED)/setup.php
	cp shared/htaccess $(SHARED)/.htaccess
	cp shared/app.htaccess $(SHARED)/linkrot-app/.htaccess

# The zip of it, reproducible: sorted, fixed times (UTC, zip stores local time) and permissions, no extra attributes.
shared-dist: shared
	find $(SHARED) -type d -exec chmod 755 {} + && find $(SHARED) -type f -exec chmod 644 {} +
	find $(SHARED)/linkrot-app/bin -type f ! -name '*.php' -exec chmod 755 {} +
	chmod 755 $(SHARED)/linkrot-app/install.sh
	find $(SHARED) -exec env TZ=UTC touch -h -d @$(MTIME) {} +
	rm -f $(ZIP)
	cd $(SHARED) && find . -mindepth 1 -type f | sed 's|^\./||' | LC_ALL=C sort | TZ=UTC zip -X -q -@ ../../$(ZIP)
	@if unzip -Z1 $(ZIP) | grep -qE '(^|/)(tests?|vendor/phpunit|vendor/phpstan)(/|$$)'; then echo "the zip contains files that do not belong into it"; exit 1; fi
	@echo $(ZIP)

# Unpacks the zip like a user and checks its layout and that it runs without APCu (needs no composer).
shared-test: shared-dist
	scripts/shared-test.sh $(ZIP)

# Sample pages of the download site for every icon type, to open in a browser (build/preview/index.html).
preview:
	php scripts/preview.php

run: install
	@mkdir -p $(DATA_DIR)/localhost/files
	@test -f $(DATA_DIR)/global-config.php || printf "<?php\nreturn ['hosts' => ['localhost']];\n" > $(DATA_DIR)/global-config.php
	@test -f $(DATA_DIR)/localhost/config.php || printf "<?php\nreturn [\n    'download_mode' => 'php',\n];\n" > $(DATA_DIR)/localhost/config.php
	LINKROT_DATA=$(DATA_DIR) php app/bin/migrate
	LINKROT_DATA=$(DATA_DIR) php -d apc.enable_cli=1 -S localhost:$(PORT) -t htdocs htdocs/index.php

test:
	php -d apc.enable_cli=1 $(BIN)/phpunit
	@# once more without APCu, as on shared hosting: the limiter falls back to SQLite
	php -d apc.enable_cli=0 $(BIN)/phpunit --filter 'RateLimiter'

# Needs Xdebug (or PCOV). The line coverage of app/src as text.
coverage:
	XDEBUG_MODE=coverage php -d apc.enable_cli=1 $(BIN)/phpunit --coverage-text

lint:
	shellcheck app/install.sh scripts/dist-test.sh scripts/stamp-version.sh scripts/build-assets.sh scripts/shared-test.sh
	cd .. && shellcheck -x -s sh docker/lib.sh docker/linkrot-start docker/linkrot-tls docker/linkrot-admin linkrot-admin
	@if command -v node >/dev/null; then node --check htdocs/assets/page.js && node --check app/src/Setup/assets/setup.js; else echo 'node not found, page.js and setup.js are not syntax checked'; fi
	$(BIN)/phpstan analyse --memory-limit=512M --no-progress
	$(BIN)/rector process --dry-run --no-progress-bar
	cd app && vendor/bin/php-cs-fixer fix --config ../.php-cs-fixer.dist.php --dry-run --diff

# Known vulnerabilities of the locked dependencies (needs the network); fails on any advisory.
audit:
	composer --working-dir=app audit --locked

# The release tarball must be bit for bit the same whoever builds it: build twice with different umasks and compare.
repro:
	@set -e; v=0.0.0-repro; t=build/linkrot-server-$$v.tar.gz; \
	rm -rf build; $(MAKE) --no-print-directory dist VERSION=$$v >/dev/null; a=$$(sha256sum $$t | cut -d' ' -f1); \
	(umask 077; rm -rf build; $(MAKE) --no-print-directory dist VERSION=$$v >/dev/null); b=$$(sha256sum $$t | cut -d' ' -f1); \
	if [ "$$a" = "$$b" ]; then echo "reproducible: $$a"; else echo "NOT reproducible: $$a != $$b"; exit 1; fi; \
	z=build/linkrot-shared-$$v.zip; \
	$(MAKE) --no-print-directory shared-dist VERSION=$$v >/dev/null; a=$$(sha256sum $$z | cut -d' ' -f1); \
	(umask 077; rm -rf build/shared $$z; $(MAKE) --no-print-directory shared-dist VERSION=$$v >/dev/null); b=$$(sha256sum $$z | cut -d' ' -f1); \
	if [ "$$a" = "$$b" ]; then echo "reproducible: $$a ($$z)"; else echo "NOT reproducible: $$a != $$b ($$z)"; exit 1; fi

fmt:
	$(BIN)/rector process --no-progress-bar
	cd app && vendor/bin/php-cs-fixer fix --config ../.php-cs-fixer.dist.php

clean:
	rm -rf build .phpunit.cache .php-cs-fixer.cache

precommit: lint test
