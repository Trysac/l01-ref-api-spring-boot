"""Local validation runner (protocol §3.4): runs a target's steps and appends to devlog/ci.jsonl.

Usage: python scripts/run_ci.py <ci|e2e|eval|load> [--no-log]

Every run, green or red, appends exactly one `devlog.v1` line of type `ci`. Steps run in
order and stop at the first failure; the failing step name is recorded. Standard library only.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET  # parses our own Gradle/JUnit reports only
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LIMA = dt.timezone(dt.timedelta(hours=-5))
GRADLE = [str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")), "--no-daemon",
          "--max-workers=2", "--console=plain"]
PY = [sys.executable]

Step = tuple[str, list[str]]

TARGETS: dict[str, list[Step]] = {
    "ci": [
        ("build-and-tests", [*GRADLE, "clean", "build", "jacocoTestCoverageVerification"]),
        ("conformance-fast", [*PY, "scripts/conformance.py", "--fast"]),
        ("secrets", ["gitleaks", "detect", "--no-banner", "--redact", "--source", "."]),
    ],
    "e2e": [
        ("boot-jar", [*GRADLE, "bootJar"]),
        ("conformance-full", [*PY, "scripts/conformance.py"]),
    ],
    "eval": [
        ("boot-jar", [*GRADLE, "bootJar"]),
        ("acceptance", [*PY, "scripts/conformance.py", "--only", "acceptance"]),
    ],
    "load": [
        ("boot-jar", [*GRADLE, "bootJar"]),
        ("race", [*PY, "scripts/conformance.py", "--only", "race"]),
    ],
}


def _git(*args: str) -> str:
    git = shutil.which("git") or "git"
    out = subprocess.run([git, *args], cwd=ROOT, capture_output=True, text=True, check=False)
    return out.stdout.strip() or "unknown"


def _junit_counts(since: float) -> tuple[int, int, int]:
    total = failed = skipped = 0
    patterns = [ROOT / "build" / "test-results" / "test", ROOT / "reports" / "conformance"]
    for folder in patterns:
        for report in folder.glob("*.xml"):
            if report.stat().st_mtime < since:
                continue
            root = ET.parse(report).getroot()
            suites = [root] if root.tag == "testsuite" else list(root.iter("testsuite"))
            for suite in suites:
                total += int(suite.get("tests", 0))
                failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
                skipped += int(suite.get("skipped", 0))
    return total, failed, skipped


def run(target: str, log: bool) -> int:
    started_wall = time.time()
    started = time.monotonic()
    failed_step: str | None = None
    for name, argv in TARGETS[target]:
        exe = shutil.which(argv[0]) or (argv[0] if Path(argv[0]).exists() else None)
        print(f"\n=== [{target}] {name}: {' '.join(argv)}", flush=True)
        if exe is None:
            print(f"ERROR: '{argv[0]}' not found", file=sys.stderr)
            failed_step = name
            break
        t0 = time.monotonic()
        code = subprocess.run([exe, *argv[1:]], cwd=ROOT, check=False).returncode
        print(f"--- {name}: {'ok' if code == 0 else f'FAILED ({code})'} "
              f"in {time.monotonic() - t0:.1f}s", flush=True)
        if code != 0:
            failed_step = name
            break
    total, failed, skipped = _junit_counts(started_wall)
    line = {
        "schema": "devlog.v1", "type": "ci",
        "at": dt.datetime.now(LIMA).isoformat(timespec="seconds"),
        "branch": _git("branch", "--show-current"), "sha": _git("rev-parse", "--short", "HEAD"),
        "target": target, "conclusion": "failure" if failed_step else "success",
        "minutes": round((time.monotonic() - started) / 60, 2), "failed_step": failed_step,
        "tests_total": total, "tests_failed": failed, "tests_skipped": skipped,
    }
    if log:
        with (ROOT / "devlog" / "ci.jsonl").open("a", encoding="utf-8", newline="\n") as fh:
            fh.write(json.dumps(line, ensure_ascii=False) + "\n")
    print("\n" + json.dumps(line, indent=2))
    return 1 if failed_step else 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=sorted(TARGETS))
    parser.add_argument("--no-log", action="store_true")
    args = parser.parse_args()
    return run(args.target, log=not args.no_log)


if __name__ == "__main__":
    sys.exit(main())
