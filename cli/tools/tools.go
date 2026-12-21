//go:build tools

// Package tools pins the versions of the tools of the CLI (make -C cli lint, audit, fmt), which run with
// go tool -modfile=tools/go.mod. The imports make them direct requirements, which Dependabot keeps up to date.
package tools

import (
	_ "github.com/golangci/golangci-lint/v2/cmd/golangci-lint"
	_ "golang.org/x/vuln/cmd/govulncheck"
	_ "mvdan.cc/gofumpt"
)
