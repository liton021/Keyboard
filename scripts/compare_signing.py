#!/usr/bin/env python3
import re
import sys
from pathlib import Path

def digest(path):
    match = re.search(r'certificate SHA-256 digest: (\S+)', Path(path).read_text())
    if not match:
        raise SystemExit(f'Certificate digest missing: {path}')
    return match[1]

if digest(sys.argv[1]) == digest(sys.argv[2]):
    print('The build-6 signing certificate matches: direct update is possible.')
else:
    print('The build-6 certificate differs: it used an unavailable temporary debug key.')
    print('Direct update from build-6 is not possible. The native release uses a persistent signing key.')
