#!/usr/bin/env python3
"""Check the built artifact rather than trusting source dependency removal."""
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as apk:
    names = apk.namelist()
    forbidden = [n for n in names if 'flutter' in n.lower() or n.endswith('/libapp.so')]
    if forbidden:
        raise SystemExit(f'Flutter runtime/assets remain: {forbidden}')
    assert 'AndroidManifest.xml' in names
    assert any(n.endswith('.dex') for n in names)
    assert any('dictionaries/words_bn.txt' in n for n in names)
    for language in ('bn', 'en'):
        assert apk.read(f'assets/dictionaries/context_{language}.tsv').startswith(b'# lipiswar-context-v1\n')
    assert any('avro/AvroPhonetic.tsv' in n for n in names)
print('Native APK verified: no Flutter runtime/assets; Bangla grammar/dictionaries present.')
