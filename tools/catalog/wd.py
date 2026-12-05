"""Harvest Arabic-labelled food items from Wikidata, one class at a time.

Writes /tmp/h_wd.json: {ar_label: {"qid":.., "classes":[...], "aliases":[...]}}
Resumable: classes already done are skipped.
Usage: python3 wd.py [--budget 90] [--depth 2]
"""
import json, os, sys, time, urllib.parse, urllib.request

EP = 'https://query.wikidata.org/sparql'
UA = 'matbakhy-build/1.0 (offline cookbook ingredient catalog; contact techegyptian)'
OUT = '/tmp/h_wd.json'

CLASSES = [
    ('veg', 'Q11004'),        # vegetable
    ('veg', 'Q3314483'),      # fruit
    ('spice', 'Q42527'),      # spice
    ('spice', 'Q207123'),     # herb
    ('carb', 'Q379813'),      # legume
    ('carb', 'Q23400'),       # cereal grain
    ('pantry', 'Q11004x'),    # placeholder replaced below
    ('dairy', 'Q10943'),      # cheese
    ('dairy', 'Q185217'),     # dairy product
    ('protein', 'Q10990'),    # meat
    ('protein', 'Q600396'),   # fish as food
    ('protein', 'Q192995'),   # seafood
    ('pantry', 'Q427457'),    # cooking oil
    ('pantry', 'Q6543320'),   # edible mushroom
    ('pantry', 'Q380817'),    # condiment
    ('pantry', 'Q25403900'),  # food ingredient
    ('pantry', 'Q12837'),     # staple food
    ('pantry', 'Q11004nut'),  # placeholder
]
CLASSES = [c for c in CLASSES if not c[1].endswith('x') and not c[1].endswith('nut')]


def sparql(q):
    url = EP + '?' + urllib.parse.urlencode({'query': q, 'format': 'json'})
    req = urllib.request.Request(url, headers={'User-Agent': UA, 'Accept': 'application/sparql-results+json'})
    for a in range(2):
        try:
            with urllib.request.urlopen(req, timeout=55) as r:
                return json.load(r)
        except Exception as e:
            print('sparql fail', str(e)[:80], file=sys.stderr)
            if a == 1:
                return {}
            time.sleep(3)
    return {}


def query(cls, depth=2):
    path = 'wdt:P31/wdt:P279' + ('*' if depth > 1 else '')
    if depth == 0:
        path = 'wdt:P31'
    return '''SELECT ?item ?label (GROUP_CONCAT(DISTINCT ?alias; separator="|") AS ?aliases) WHERE {
  ?item %s wd:%s .
  ?item rdfs:label ?label . FILTER(LANG(?label)="ar")
  OPTIONAL { ?item skos:altLabel ?alias . FILTER(LANG(?alias)="ar") }
} GROUP BY ?item ?label LIMIT 4000''' % (path, cls)


state = {'items': {}, 'done': []}
if os.path.exists(OUT):
    try:
        state = json.load(open(OUT, encoding='utf-8'))
    except Exception:
        pass

start = time.time()
budget = 90.0
depth = 2
args = sys.argv
for i, a in enumerate(args):
    if a == '--budget':
        budget = float(args[i + 1])
    if a == '--depth':
        depth = int(args[i + 1])

for root, cls in CLASSES:
    if cls in state['done'] or time.time() - start > budget:
        continue
    d = sparql(query(cls, depth))
    rows = d.get('results', {}).get('bindings', [])
    n = 0
    for b in rows:
        lab = b['label']['value'].strip()
        if not lab or len(lab) > 40:
            continue
        qid = b['item']['value'].rsplit('/', 1)[-1]
        e = state['items'].setdefault(lab, {'qid': qid, 'classes': [], 'aliases': []})
        if root not in e['classes']:
            e['classes'].append(root)
        for al in (b.get('aliases', {}).get('value') or '').split('|'):
            al = al.strip()
            if al and al != lab and len(al) <= 40 and al not in e['aliases']:
                e['aliases'].append(al)
        n += 1
    state['done'].append(cls)
    json.dump(state, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False)
    print('%s %s rows=%d' % (cls, root, n), file=sys.stderr)

json.dump(state, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False)
print('done=%d/%d labels=%d' % (len(state['done']), len(CLASSES), len(state['items'])))
