# l01-ref-api-spring-boot — every validation is local (protocol §3.4); no GitHub Actions.
SHELL := /bin/sh
.DEFAULT_GOAL := help
export JAVA_HOME ?= C:/Users/jmgom/.jdks/corretto-25.0.3
GRADLE := ./gradlew --no-daemon --max-workers=2
PY ?= python
SPEC_TAG ?= v1.0.0

.PHONY: help setup spec ci e2e eval load run seed bench test conformance report

help: ## List targets
	@grep -hE '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN{FS=":.*?## "}{printf "  %-14s %s\n", $$1, $$2}'

setup: spec ## Resolve Gradle deps, prepare the pinned spec checkout, install the pre-push hook
	$(GRADLE) dependencies -q > /dev/null
	git config core.hooksPath .githooks

spec: ## Clone r1-aforo-spec at SPEC_TAG into .aforo-spec (read only) and set it up
	@if [ ! -d .aforo-spec ]; then git clone --depth 1 --branch $(SPEC_TAG) ../r1-aforo-spec .aforo-spec; fi
	cd .aforo-spec && uv sync --frozen && npm ci --no-audit --no-fund && uv run --frozen python scripts/install_hurl.py

test: ## Unit, slice and architecture tests with coverage
	$(GRADLE) test jacocoTestCoverageVerification

ci: ## Full local gate: build, tests, coverage, conformance (fast), secrets
	$(PY) scripts/run_ci.py ci

e2e: ## Full conformance suite (300-client race, 500 Schemathesis examples, Newman)
	$(PY) scripts/run_ci.py e2e

eval: ## Acceptance layer only (Hurl)
	$(PY) scripts/run_ci.py eval

load: ## Race layer only
	$(PY) scripts/run_ci.py load

run: ## Run in test mode on 127.0.0.1:20180 (fixed clock, in-memory H2)
	AFORO_TEST_MODE=true AFORO_CLOCK_FIXED=2027-03-01T12:00:00Z SERVER_PORT=20180 $(GRADLE) bootRun

seed: ## Reset the running test-mode instance on 20180 to the frozen seed
	curl -fsS -X POST http://127.0.0.1:20180/__test__/reset

bench: ## Race bench (300 clients on 50 seats) against a fresh jar, result in evidence/
	$(PY) scripts/run_ci.py load

conformance: ## Run the suite against TARGET and NON_TEST (any implementation)
	cd .aforo-spec && uv run --frozen aforo-conformance run --target $(TARGET) --non-test-target $(NON_TEST) --label L01

report: ## Regenerate docs/development-report.md from devlog/
	$(PY) scripts/devlog_report.py
