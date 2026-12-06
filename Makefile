# Root Makefile: forwards targets to every part that has a Makefile.
PARTS := $(patsubst %/Makefile,%,$(wildcard server/Makefile cli/Makefile))
# the Android app only where its toolchain is: a JDK and the SDK (in .tools/ or JAVA_HOME and ANDROID_HOME)
ifneq ($(or $(wildcard .tools/android-sdk),$(ANDROID_HOME)),)
PARTS += android
endif

TARGETS := install build dist run test lint audit repro fmt clean precommit

.PHONY: $(TARGETS) install-hooks showcase

# `run` is deliberately not forwarded: server and cli are started separately.
$(filter-out run,$(TARGETS)):
	@set -e; for p in $(PARTS); do echo "==> $$p: $@"; $(MAKE) -C $$p $@; done

run:
	@echo "run a part directly: make -C server run | make -C cli run"; exit 2

install-hooks:
	git config core.hooksPath .githooks
	@echo "git hooks enabled (.githooks)"

# The images of the README (docs/img): screenshots with headless Chromium and a recording of the CLI. Not part of the
# other targets, it needs a browser and node.
showcase:
	docs/showcase/build.sh
