"""Paced, resumable crawl of Arabic Wikipedia food category trees.

Writes /tmp/ing_crawl.json:
  {"titles": {title: [roots]}, "cats_done": [cat, ...], "queue": [[cat, root, depth], ...]}
Re-run to resume; --budget N stops after N seconds and saves.

Usage: python3 crawl2.py [--budget 90]
"""
import json, os, sys, time, urllib.parse, urllib.request

API = 'https://ar.wikipedia.org/w/api.php'
UA = 'matbakhy-build/1.0 (offline cookbook ingredient catalog; contact techegyptian)'
STATE = '/tmp/ing_crawl.json'
PACE = 1.1  # seconds between requests; faster gets HTTP 429
_last = [0.0]


def api(params):
    wait = PACE - (time.time() - _last[0])
    if wait > 0:
        time.sleep(wait)
    params = dict(params)
    params['format'] = 'json'
    params['formatversion'] = '2'
    url = API + '?' + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={'User-Agent': UA})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=25) as r:
                data = json.load(r)
            _last[0] = time.time()
            return data
        except Exception as e:
            _last[0] = time.time()
            if attempt == 2:
                print('api failed %s %s' % (params.get('list') or params.get('titles'), e), file=sys.stderr)
                return {}
            time.sleep(4)


def find_category(term):
    d = api({'action': 'query', 'list': 'search', 'srsearch': term, 'srnamespace': '14', 'srlimit': '3'})
    return [h['title'] for h in d.get('query', {}).get('search', [])]


def members(cat, limit=500):
    out, cont = [], None
    while True:
        p = {'action': 'query', 'list': 'categorymembers', 'cmtitle': cat,
             'cmlimit': str(limit), 'cmprop': 'title|ns'}
        if cont:
            p['cmcontinue'] = cont
        d = api(p)
        for m in d.get('query', {}).get('categorymembers', []):
            out.append((m['title'], m['ns']))
        cont = d.get('continue', {}).get('cmcontinue')
        if not cont or len(out) >= 1500:
            break
    return out


SEEDS = [
    ('veg', ['خضروات', 'فواكه']),
    ('spice', ['توابل', 'أعشاب']),
    ('carb', ['بقوليات', 'حبوب']),
    ('protein', ['لحوم', 'أسماك', 'دواجن']),
    ('dairy', ['أجبان', 'ألبان']),
    ('pantry', ['مكسرات', 'مكونات الطعام']),
]

BLOCK = ['قائمة', 'قوائم', 'بوابة', 'أمراض', 'شركة', 'مطعم', 'حرب', 'محمية', 'متحف',
         'نادي', 'قرن', 'سنة', 'أعلام', 'مبان', 'مبانٍ', 'مطار', 'محافظة', 'قرية']

state = {'titles': {}, 'cats_done': [], 'queue': []}
if os.path.exists(STATE):
    try:
        state.update(json.load(open(STATE, encoding='utf-8')))
    except Exception:
        pass

if not state['cats_done'] and not state['queue']:
    for root, terms in SEEDS:
        for t in terms:
            for c in find_category(t)[:2]:
                if [c, root, 0] not in state['queue']:
                    state['queue'].append([c, root, 0])
    print('seeded %d categories' % len(state['queue']), file=sys.stderr)

start = time.time()
budget = 90.0
for i, a in enumerate(sys.argv):
    if a == '--budget':
        budget = float(sys.argv[i + 1])

while state['queue'] and time.time() - start < budget:
    cat, root, depth = state['queue'].pop(0)
    ms = members(cat)
    for title, ns in ms:
        if ns == 0:
            state['titles'].setdefault(title, [])
            if root not in state['titles'][title]:
                state['titles'][title].append(root)
        elif ns == 14 and depth < 2 and not any(b in title for b in BLOCK):
            if not any(q[0] == title for q in state['queue']):
                state['queue'].append([title, root, depth + 1])
    state['cats_done'].append(cat)
    json.dump(state, open(STATE, 'w', encoding='utf-8'), ensure_ascii=False)

json.dump(state, open(STATE, 'w', encoding='utf-8'), ensure_ascii=False)
print('cats_done=%d queue=%d titles=%d' % (len(state['cats_done']), len(state['queue']), len(state['titles'])))
