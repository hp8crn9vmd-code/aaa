#!/usr/bin/env python3
"""Report all required binary inputs without inspecting their implementation."""
import argparse
import hashlib
from pathlib import Path
import sys
from build_local import INPUTS

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("sdk_dir", type=Path)
    args = parser.parse_args()
    failed = False
    for name, expected in INPUTS.items():
        path = args.sdk_dir / name
        if not path.is_file():
            print(f"MISSING {name}")
            failed = True
            continue
        with path.open("rb") as stream:
            actual = hashlib.file_digest(stream, "sha256").hexdigest()
        if actual != expected:
            print(f"MISMATCH {name}: {actual}")
            failed = True
        else:
            print(f"PASS {name}: {actual}")
    print("Binary hash checks do not establish use authorization or device compatibility.")
    return 1 if failed else 0

if __name__ == "__main__":
    sys.exit(main())
