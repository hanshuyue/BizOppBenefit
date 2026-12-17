"""Build a staging archive from already-tested artifacts without local data or secrets."""
from __future__ import annotations

import argparse
import hashlib
import tarfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEMPLATES = (
    "README.md", "bizopp.service", "bizopp-backup.service", "bizopp-backup.timer", "bizopp-backup-check.service", "bizopp-backup-check.timer",
    "bizopp-config-backup.service", "bizopp-config-backup.timer", "bizopp-config-backup-check.service", "bizopp-config-backup-check.timer",
    "app.env.example", "backup.cnf.example", "backup.env.example", "nginx.conf.example", "nginx-public.conf.example",
    "backup-mysql.sh", "backup-config.sh", "backup-config-from-credentials.sh", "restore-config-empty.sh", "restore-mysql-gpg-empty.sh", "verify-latest-backup.sh",
)


def add_file(archive: tarfile.TarFile, path: Path, name: str, mode: int) -> None:
    if path.is_symlink() or not path.is_file():
        raise ValueError(f"Not a regular file: {path}")
    info = archive.gettarinfo(str(path), arcname=name)
    info.mode = mode
    info.uid = info.gid = 0
    info.uname = info.gname = ""
    with path.open("rb") as source:
        archive.addfile(info, source)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, required=True, help="New .tar.gz path; existing files are never replaced")
    args = parser.parse_args()
    output = args.output.resolve()
    if not output.name.endswith(".tar.gz"):
        raise ValueError("Output must end in .tar.gz")
    manifest = output.with_name(output.name + ".sha256")
    if output.exists() or manifest.exists():
        raise FileExistsError("Output or checksum already exists")
    jar = ROOT / "backend/target/opportunity-0.0.1-SNAPSHOT.jar"
    dist = ROOT / "frontend/dist"
    if not (dist / "index.html").is_file():
        raise FileNotFoundError("Build the frontend first")
    with tarfile.open(output, "x:gz") as archive:
        add_file(archive, jar, "app/app.jar", 0o644)
        for path in sorted(dist.rglob("*")):
            if path.is_symlink():
                raise ValueError("Frontend build contains a symlink")
            if path.is_file():
                add_file(archive, path, "web/" + path.relative_to(dist).as_posix(), 0o644)
        for name in TEMPLATES:
            add_file(archive, ROOT / "deploy/linux" / name, "deploy/" + name, 0o755 if name.endswith(".sh") else 0o644)
    with output.open("rb") as data:
        digest = hashlib.file_digest(data, "sha256").hexdigest()
    with manifest.open("x", encoding="ascii") as target:
        target.write(digest + "\n")
    print(f"Created staging archive: {output}\nSHA-256: {digest}")


if __name__ == "__main__":
    main()
