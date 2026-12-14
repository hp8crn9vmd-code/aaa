#!/usr/bin/env python3
"""Import only the byte-identical, non-projection foundation; never fetch SDK source."""
import csv
import hashlib
import pathlib
import subprocess
import tempfile
import os

ROOT = pathlib.Path(__file__).resolve().parents[1]
REV = "372698938112e7d95bab4fa597d833ecdc0d05e2"
SOURCE = "https://github.com/hp8crn9vmd-code/headswap_desk.git"

def git(directory, *args):
    return subprocess.check_output(["git", "-C", str(directory), *args])

def main():
    with (ROOT / "migration/headswap-foundation.tsv").open(newline="") as stream:
        rows = list(csv.DictReader(stream, delimiter="\t"))
    selected = [r for r in rows if r["classification"] == "retained" and r["path"] != "README.md"]
    assert len(selected) == 563, "Unexpected import inventory"
    with tempfile.TemporaryDirectory(prefix="aaa-headswap-") as tmp:
        git(tmp, "init", "-q")
        git(tmp, "fetch", "--depth=1", "--no-tags", SOURCE, REV)
        assert git(tmp, "rev-parse", "FETCH_HEAD").decode().strip() == REV
        staged = []
        for row in selected:
            path = row["path"]
            rel = pathlib.PurePosixPath(path)
            if rel.is_absolute() or ".." in rel.parts or ".git" in rel.parts:
                raise ValueError("Unsafe manifest path")
            dest = ROOT.joinpath(*rel.parts)
            if not dest.resolve().is_relative_to(ROOT):
                raise ValueError("Unsafe destination")
            entry = git(tmp, "ls-tree", REV, "--", path).decode().split()
            if not entry or entry[0] not in ("100644", "100755") or entry[1] != "blob":
                raise ValueError("Not a regular source file: " + path)
            data = git(tmp, "show", REV + ":" + path)
            if hashlib.sha256(data).hexdigest() != row["upstream_sha256"]:
                raise ValueError("Source digest mismatch: " + path)
            if dest.exists() and (not dest.is_file() or dest.read_bytes() != data):
                raise ValueError("Refusing to overwrite modified file: " + path)
            staged.append((dest, data, entry[0]))
        for dest, data, mode in staged:
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(data)
            os.chmod(dest, 0o755 if mode == "100755" else 0o644)
    print(f"Verified and imported {len(selected)} unchanged files. Mixed files and retired protocol files were not copied.")

if __name__ == "__main__":
    main()
