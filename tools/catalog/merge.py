"""Merge curated extra ingredients into /tmp/lib/catalog.js (the app's ING source).

- reads existing ING from /tmp/lib/catalog.js
- reads tools/catalog/data/extra_*.json  ({n,e,c,a})
- dedupes on a normalized Arabic key, merging aliases into the existing entry
- drops forbidden words (pork/alcohol) and junk
- writes /tmp/lib/catalog.js and /tmp/mb/catalog.js
Prints counts: ingredients, entries with aliases, total searchable names.
"""
import glob, json, os, re, sys

SRC = '/tmp/lib/catalog.js'
REPO = '/tmp/mb/catalog.js'
DATA = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'data')

DIAC = re.compile(r'[\u064B-\u0652\u0670\u0640]')
FORBIDDEN = ['خنزير', 'بيكون', 'ببروني', 'بيبروني', 'بيرة', 'نبيذ', 'خمور', 'سلامي خنزير', 'لحم مقدد']
DEFAULT_EMOJI = {'veg': '🥬', 'protein': '🍗', 'dairy': '🧀', 'carb': '🍚', 'spice': '🌿', 'pantry': '🧂'}


def norm(s):
    s = DIAC.sub('', s.strip())
    s = s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
    s = s.replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي')
    s = re.sub(r'\s+', ' ', s)
    return s


def load_existing():
    txt = open(SRC, encoding='utf-8').read()
    m = re.search(r'var ING = (\[.*?\]);', txt, re.S)
    if not m:
        raise SystemExit('ING not found in ' + SRC)
    return json.loads(m.group(1))


def main():
    ing = load_existing()
    before = len(ing)
    index = {norm(i['n']): i for i in ing}
    alias_of = {}
    added, merged_alias, skipped = 0, 0, 0
    for f in sorted(glob.glob(os.path.join(DATA, 'extra_*.json'))):
        for e in json.load(open(f, encoding='utf-8'))['entries']:
            n = (e.get('n') or '').strip()
            if not n or any(b in n for b in FORBIDDEN):
                skipped += 1
                continue
            k = norm(n)
            tgt = index.get(k)
            if tgt is not None:
                for al in e.get('a') or []:
                    if al and norm(al) not in {norm(x) for x in ([tgt['n']] + tgt.get('a', []))}:
                        tgt.setdefault('a', []).append(al)
                        merged_alias += 1
                continue
            c = e.get('c') or 'pantry'
            entry = {'n': n, 'e': e.get('e') or DEFAULT_EMOJI[c], 'c': c}
            als = [al for al in (e.get('a') or []) if al and norm(al) != k]
            if als:
                entry['a'] = als
            ing.append(entry)
            index[k] = entry
            added += 1
    cats = json.loads(re.search(r'var CATS = (\[.*?\]);', open(SRC, encoding='utf-8').read(), re.S).group(1))
    out = ['/* مطبخي — كتالوج المكونات (مصدر الحقيقة) */',
           'var CATS = ' + json.dumps(cats, ensure_ascii=False) + ';',
           'var ING = ' + json.dumps(ing, ensure_ascii=False) + ';']
    for p in (SRC, REPO):
        open(p, 'w', encoding='utf-8').write('\n'.join(out) + '\n')
    names = sum(1 for i in ing for _ in [i['n']] + i.get('a', []))
    withal = sum(1 for i in ing if i.get('a'))
    print('ingredients %d -> %d (+%d)  with_aliases=%d  searchable_names=%d  alias_merged=%d  skipped=%d'
          % (before, len(ing), added, withal, names, merged_alias, skipped))
    by = {}
    for i in ing:
        by[i['c']] = by.get(i['c'], 0) + 1
    print('by type', json.dumps(by, ensure_ascii=False))


main()
