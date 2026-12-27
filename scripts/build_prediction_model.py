#!/usr/bin/env python3
"""Build compact word/continuation counts from the Tatoeba detailed exports."""
import argparse
import bz2
from collections import Counter, defaultdict
import hashlib
from pathlib import Path
import re
import unicodedata


ASSETS = Path(__file__).resolve().parents[1] / 'android/app/src/main/assets'
EXPORT = 'https://downloads.tatoeba.org/exports/per_language/{iso}/{iso}_sentences_detailed.tsv.bz2'
TOKEN = {'ben': re.compile(r'[\u0981-\u09e3\u09f0-\u09f1]+'), 'eng': re.compile(r"[a-z]+(?:'[a-z]+)*")}
NAMES = {lang: set(unicodedata.normalize('NFC', words).split()) for lang, words in {
    'eng': 'tom mary john alice bob boston muiriel',
    'ben': 'টম টমকে টমের মেরি মেরিকে মেরির',
}.items()}


def build(source, iso):
    words = Counter()
    pairs, triples = defaultdict(Counter), defaultdict(Counter)
    authors = set()
    seen = set()
    with bz2.open(source, 'rt', encoding='utf-8') as rows:
        for line in rows:
            sid, lang, text, author, *_ = line.rstrip('\n').split('\t')
            # Deterministic ~1/5 English sample; the smaller Bengali export uses all rows.
            if lang != iso or not author or author == r'\N' or (iso == 'eng' and int(sid) % 5):
                continue
            text = unicodedata.normalize('NFC', text.lower().replace('’', "'").replace('\u200c', '').replace('\u200d', ''))
            for sentence in re.split(r'[.!?।…;:]+', text):
                tokens = tuple(TOKEN[iso].findall(sentence))
                if (not 3 <= len(tokens) <= 16 or tokens in seen or any(len(w) > 32 for w in tokens) or
                        any(c.isdigit() for c in sentence) or NAMES[iso].intersection(tokens) or
                        any(c.isalpha() for c in TOKEN[iso].sub('', sentence))):
                    continue
                seen.add(tokens)
                authors.add(author)
                words.update(tokens)
                for a, b in zip(tokens, tokens[1:]):
                    pairs[a][b] += 1
                for a, b, c in zip(tokens, tokens[1:], tokens[2:]):
                    triples[(a, b)][c] += 1

    def top(counts, limit, minimum):
        return sorted(((w, n) for w, n in counts.items() if n >= minimum), key=lambda x: (-x[1], x[0]))[:limit]

    yield f'# {len(seen)} filtered sentences; Tatoeba CC BY 2.0 FR; see licenses/Tatoeba-CC-BY-2.0-FR.txt'
    for word, count in top(words, 7500, 2):
        yield f'U\t{word}\t{count}'
    for index, groups, per_context, budget, minimum in [(1, pairs, 12, 6000, 2), (2, triples, 8, 8500, 2)]:
        active = []
        for key, counts in groups.items():
            continuations = top(counts, per_context, minimum)
            if continuations:
                active.append((key, continuations))
        active.sort(key=lambda x: (-sum(n for _, n in x[1]), x[0]))
        for key, continuations in active[:budget]:
            context = ' '.join(key) if index == 2 else key
            yield f'{index}\t{context}\t' + '\t'.join(f'{word}:{count}' for word, count in continuations)
    yield authors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source_dir', type=Path, help='Directory containing the ben/eng detailed .tsv.bz2 exports')
    args = parser.parse_args()
    proof = []
    for iso, language in [('ben', 'bn'), ('eng', 'en')]:
        source = args.source_dir / f'{iso}_sentences_detailed.tsv.bz2'
        with source.open('rb') as data:
            digest = hashlib.file_digest(data, 'sha256').hexdigest()
        with (ASSETS / 'dictionaries' / f'context_{language}.tsv').open('w', encoding='utf-8', newline='\n') as model:
            model.write('# lipiswar-context-v1\n')
            for part in build(source, iso):
                if isinstance(part, set):
                    contributors = ', '.join(sorted(part, key=lambda name: (name.casefold(), name)))
                else:
                    model.write(part + '\n')
        proof.append(f'{iso}: {EXPORT.format(iso=iso)}\nSource SHA-256: {digest}\nContributors represented in the filtered source:\n{contributors}\n')
    (ASSETS / 'licenses' / 'Tatoeba-CC-BY-2.0-FR.txt').write_text(
        'Prediction word/continuation counts derived from sentences by Tatoeba contributors.\n'
        'Source: https://tatoeba.org/ · license: Creative Commons Attribution 2.0 France\n'
        'https://creativecommons.org/licenses/by/2.0/fr/legalcode\n'
        'Snapshot: 2026-12-26. Modification: normalization, filtering, and aggregation\n'
        'into word, bigram and trigram counts, with no raw sentence dump included.\n\n'
        + '\n'.join(proof), encoding='utf-8')


if __name__ == '__main__':
    main()
