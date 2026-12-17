"""Sample pg_stat_activity of the compose PostgreSQL while a load runs (docker phase D6).

Every --interval seconds it counts, for the `aforo` database, the backends waiting on a lock
(`wait_event_type = 'Lock'`), the active ones and all of them, through `docker exec ... psql`
(no port published). It stops after --seconds or when the file given by --stop-file appears,
then prints a JSON summary and writes it to --out. Standard library only.

Usage: python scripts/pg_lock_sample.py --out reports/pg-locks.json [--seconds 600] [--stop-file F]
"""

from __future__ import annotations

import argparse
import json
import subprocess
import time
from collections import Counter
from pathlib import Path

QUERY = ("select count(*) filter (where wait_event_type = 'Lock'), "
         "count(*) filter (where state = 'active'), count(*), "
         "coalesce(string_agg(distinct wait_event, ',') filter (where wait_event_type = 'Lock'), '') "
         "from pg_stat_activity where datname = 'aforo' and pid <> pg_backend_pid()")


def sample(container: str) -> tuple[int, int, int, str] | None:
    out = subprocess.run(["docker", "exec", container, "psql", "-U", "aforo", "-d", "aforo", "-At", "-F", "|",
                          "-c", QUERY], capture_output=True, text=True, check=False)
    if out.returncode != 0 or not out.stdout.strip():
        return None
    waiting, active, total, events = out.stdout.strip().split("|")
    return int(waiting), int(active), int(total), events


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--container", default="aforo-l01-postgres-1")
    parser.add_argument("--interval", type=float, default=0.25)
    parser.add_argument("--seconds", type=float, default=600)
    parser.add_argument("--stop-file")
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    stop = Path(args.stop_file) if args.stop_file else None
    samples: list[tuple[float, int, int, int]] = []
    events: Counter[str] = Counter()
    started = time.monotonic()
    while time.monotonic() - started < args.seconds and not (stop and stop.exists()):
        row = sample(args.container)
        if row is not None:
            samples.append((round(time.monotonic() - started, 2), row[0], row[1], row[2]))
            events.update(e for e in row[3].split(",") if e)
        time.sleep(args.interval)
    with_waits = [s for s in samples if s[1] > 0]
    summary = {
        "samples": len(samples),
        "seconds": round(time.monotonic() - started, 1),
        "samplesWithLockWaits": len(with_waits),
        "maxLockWaiters": max((s[1] for s in samples), default=0),
        "maxActive": max((s[2] for s in samples), default=0),
        "maxBackends": max((s[3] for s in samples), default=0),
        "lockWaitEvents": dict(events.most_common()),
        "series": samples,
    }
    Path(args.out).parent.mkdir(parents=True, exist_ok=True)
    Path(args.out).write_text(json.dumps(summary, indent=1), encoding="utf-8", newline="\n")
    print(json.dumps({k: v for k, v in summary.items() if k != "series"}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
