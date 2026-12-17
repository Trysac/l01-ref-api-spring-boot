"""Run the Aforo conformance suite (r1-aforo-spec) against this implementation.

Starts the boot jar twice on loopback: in test mode on 20180 (target) and without test mode
on 20181 (`--non-test-target`, mandatory for the security verdict), waits for /readyz, runs
`aforo-conformance run` from the sibling checkout of r1-aforo-spec, and stops both. JUnit
reports land in reports/conformance/, the summary in evidence/ (spec repo conventions).

Usage: python scripts/conformance.py [--fast] [--only acceptance,race]

Docker phase: AFORO_CONFORMANCE_TARGET (a running test-mode API, e.g. the compose stack) and
AFORO_CONFORMANCE_RECEIVER_URL (the host receiver as the container sees it, passed as
`--receiver-url`).
"""

from __future__ import annotations

import argparse
import os
import shutil
import socket
import subprocess
import sys
import time
import urllib.request
from contextlib import ExitStack, contextmanager
from collections.abc import Iterator
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SPEC = Path(os.environ.get("AFORO_SPEC_DIR", ROOT / ".aforo-spec"))  # make spec (tag v2.0.0)
JAVA_HOME = Path(os.environ.get("JAVA_HOME", Path.home() / ".jdks" / "corretto-25.0.3"))
TARGET_PORT, NON_TEST_PORT = 20180, 20181


def _jar() -> Path:
    jars = [j for j in (ROOT / "build" / "libs").glob("*.jar") if not j.name.endswith("-plain.jar")]
    if not jars:
        raise SystemExit("no boot jar: run ./gradlew bootJar first")
    return max(jars, key=lambda j: j.stat().st_mtime)


def _busy(port: int) -> bool:
    with socket.socket() as sock:
        sock.settimeout(1)
        return sock.connect_ex(("127.0.0.1", port)) == 0


def _ready(url: str, timeout: float = 90.0) -> None:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            with urllib.request.urlopen(f"{url}/readyz", timeout=2) as resp:  # noqa: S310
                if resp.status == 200:
                    return
        except OSError:
            pass
        time.sleep(0.5)
    raise RuntimeError(f"{url} not ready after {timeout:.0f}s")


@contextmanager
def app(port: int, test_mode: bool) -> Iterator[str]:
    if _busy(port):
        raise SystemExit(f"port {port} busy: stop the other server first")
    env = {**os.environ, "AFORO_TEST_MODE": "true" if test_mode else "false",
           "SERVER_PORT": str(port), "SERVER_ADDRESS": "127.0.0.1"}
    if test_mode:
        env["AFORO_CLOCK_FIXED"] = "2027-03-01T12:00:00Z"
    log_path = ROOT / "reports" / f"app-{port}.log"
    log_path.parent.mkdir(parents=True, exist_ok=True)
    java = JAVA_HOME / "bin" / ("java.exe" if os.name == "nt" else "java")
    with log_path.open("w", encoding="utf-8") as log:
        proc = subprocess.Popen([str(java), "-Xmx512m", "-jar", str(_jar())], cwd=ROOT, env=env,
                                stdout=log, stderr=subprocess.STDOUT)
        url = f"http://127.0.0.1:{port}"
        try:
            _ready(url)
            if proc.poll() is not None:
                raise RuntimeError(f"app on {port} exited; see {log_path}")
            yield url
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=20)
            except subprocess.TimeoutExpired:
                proc.kill()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fast", action="store_true")
    parser.add_argument("--only")
    args = parser.parse_args()
    uv = shutil.which("uv")
    if uv is None or not (SPEC / "pyproject.toml").exists():
        print(f"needs uv and a checkout of r1-aforo-spec at {SPEC}", file=sys.stderr)
        return 2
    with ExitStack() as stack:
        # AFORO_CONFORMANCE_TARGET: an already running test-mode API, e.g. the compose stack on
        # PostgreSQL 18 (docker phase D2); the non-test probe still runs the local jar.
        external = os.environ.get("AFORO_CONFORMANCE_TARGET", "").rstrip("/")
        if external:
            _ready(external)
        target = external or stack.enter_context(app(TARGET_PORT, test_mode=True))
        non_test = stack.enter_context(app(NON_TEST_PORT, test_mode=False))
        cmd = [uv, "run", "--frozen", "--project", str(SPEC), "aforo-conformance", "run",
               "--target", target, "--non-test-target", non_test, "--label", "L01"]
        if args.fast:
            cmd.append("--fast")
        if args.only:
            cmd += ["--only", args.only]
        if os.environ.get("AFORO_CONFORMANCE_RECEIVER_URL"):  # the receiver as a container sees it
            cmd += ["--receiver-url", os.environ["AFORO_CONFORMANCE_RECEIVER_URL"]]
        code = subprocess.run(cmd, cwd=SPEC, check=False).returncode
    reports = ROOT / "reports" / "conformance"
    reports.mkdir(parents=True, exist_ok=True)
    for junit in (SPEC / "reports").glob("junit-*.xml"):
        shutil.copy2(junit, reports / junit.name)
    # Full runs write their summary into the clone's evidence/<date>/: move it here so the
    # pinned checkout stays clean and the evidence lives with this implementation.
    for summary in (SPEC / "evidence").glob("20*/*-L01*"):
        dest = ROOT / "evidence" / summary.parent.name
        dest.mkdir(parents=True, exist_ok=True)
        text = summary.read_text(encoding="utf-8")
        for prefix in (str(SPEC), str(SPEC).replace("\\", "\\\\"), SPEC.as_posix()):
            text = text.replace(prefix, ".aforo-spec")  # no local user paths in evidence
        (dest / summary.name).write_text(text, encoding="utf-8", newline="\n")
        summary.unlink()
    return code


if __name__ == "__main__":
    sys.exit(main())
