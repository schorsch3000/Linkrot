# Linkrot CLI
export PATH := $(PATH):/usr/local/go/bin:$(HOME)/go/bin:$(abspath ../.tools/bin)

BIN      := bin/linkrot
VERSION  ?= dev
LDFLAGS  := -X github.com/schorsch3000/Linkrot/internal/cli.Version=$(VERSION)
# gofumpt, golangci-lint and govulncheck, in the versions of tools/go.mod (kept up to date by Dependabot)
TOOL     := go tool -modfile=tools/go.mod

.PHONY: install build dist run test release-test lint audit repro fmt clean precommit

install:
	go mod download
	go mod download -modfile=tools/go.mod

build:
	go build -trimpath -ldflags '$(LDFLAGS)' -o $(BIN) ./cmd/linkrot

# Release archives for all platforms (dist/), see scripts/dist.sh
dist:
	scripts/dist.sh $(VERSION)

run:
	go run ./cmd/linkrot $(ARGS)

test:
	go test ./...

# The scripts that make a release: dist.sh (archive times, temporary files, checksums, independence of the builder) and
# require-ci.sh (against a fake gh)
release-test:
	scripts/dist-test.sh
	../.github/scripts/require-ci-test.sh

lint:
	shellcheck scripts/dist.sh scripts/dist-test.sh ../.github/scripts/*.sh
	go vet ./...
	$(TOOL) golangci-lint run ./...
	@out="$$($(TOOL) gofumpt -l .)" || exit 1; test -z "$$out" || { echo "gofumpt would change:"; echo "$$out"; exit 1; }

# Known vulnerabilities in the dependencies and the standard library that the code really reaches (needs the
# network, vuln.go.dev); fails on any finding.
audit:
	$(TOOL) govulncheck ./...

# The release archives must be bit for bit the same whoever builds them: build twice, the second time with another umask,
# time zone and locale, and compare.
repro:
	@set -e; v=0.0.0-repro; \
	$(MAKE) --no-print-directory dist VERSION=$$v >/dev/null; a=$$(sha256sum dist/SHA256SUMS | cut -d' ' -f1); \
	(umask 077; TZ=Asia/Tokyo LC_ALL=C.UTF-8 $(MAKE) --no-print-directory dist VERSION=$$v >/dev/null); b=$$(sha256sum dist/SHA256SUMS | cut -d' ' -f1); \
	if [ "$$a" = "$$b" ]; then echo "reproducible: $$a"; else echo "NOT reproducible: $$a != $$b"; exit 1; fi

fmt:
	$(TOOL) gofumpt -w .

clean:
	rm -rf bin dist

precommit: lint test release-test
