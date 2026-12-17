"""Create the local secrets of the compose stack under deploy/secrets/ (docker phase D2).

Every value is random and generated here; existing files are kept. Nothing is printed and the
folder is git-ignored. Standard library only.
"""

from __future__ import annotations

import base64
import secrets
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "deploy" / "secrets"


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    password_file = OUT / "postgres.password"
    api_env = OUT / "api.env"
    if not password_file.exists() or not api_env.exists():
        password = secrets.token_urlsafe(36)
        secret_key = base64.b64encode(secrets.token_bytes(32)).decode("ascii")
        password_file.write_text(password, encoding="utf-8", newline="\n")
        api_env.write_text(f"SPRING_DATASOURCE_PASSWORD={password}\nAFORO_SECRET_KEY={secret_key}\n",
                           encoding="utf-8", newline="\n")
    print(f"secrets ready in {OUT.relative_to(ROOT).as_posix()} (values not shown)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
