#!/usr/bin/env python3
import os
from pathlib import Path

repo = os.environ['GITHUB_REPOSITORY']
run = os.environ['GITHUB_RUN_ID']
print(f"Native migration build for `{os.environ['GITHUB_SHA']}`.")
print(f"\n[Workflow and all check results](https://github.com/{repo}/actions/runs/{run}).")
print(f"\nBuild job: **{os.environ.get('BUILD_STATUS', 'unknown')}**. Android 24/36 jobs attach screenshots and reports when complete.")
print('\nAPK/AAB are Kotlin/Java Android builds. Existing settings are imported once from the Flutter version when app data is retained.')
print('\n`lipiswar-release.apk` is signed with the repository signing key. `lipiswar-debug.apk` and `lipiswar-tests.apk` are CI test artifacts.')
print('\nPrevious Flutter releases used temporary debug certificates. Check signing.txt before attempting an update; a certificate mismatch prevents Android from updating in place.')
log = Path(os.environ['RUNNER_TEMP']) / 'native-build.log'
if os.environ.get('BUILD_STATUS') != 'success' and log.exists():
    print('\n```text\n' + log.read_text(errors='replace')[-45000:] + '\n```')
