"""Harvest Arabic ingredient names from precise, cooking-oriented sources.

Sources (all public):
  1. ar.wikipedia list articles (قائمة الخضراوات، قائمة الفواكه …) -> page links
  2. ar.wikipedia cooking categories (whitelist of titles) -> ns=0 members
  3. Open Food Facts ingredients taxonomy -> name.ar
Saves /tmp/h_wiki.json  {title: {"src": [...], "roots": [...]}}
      /tmp/h_off.json   {ar_name: parent}
Usage: python3 harvest.py [--budget 90]
"""
import json, os, re, sys, time, urllib.parse, urllib.request

API = 'https://ar.wikipedia.org/w/api.php'
UA = 'matbakhy-build/1.0 (offline cookbook ingredient catalog; contact techegyptian)'
PACE = float(os.environ.get('MB_PACE', '1.5'))
WIKI_OUT = '/tmp/h_wiki.json'
_last = [0.0]


def api(params):
    w = PACE - (time.time() - _last[0])
    if w > 0:
        time.sleep(w)
    p = dict(params); p['format'] = 'json'; p['formatversion'] = '2'
    req = urllib.request.Request(API + '?' + urllib.parse.urlencode(p), headers={'User-Agent': UA})
    for a in range(3):
        try:
            with urllib.request.urlopen(req, timeout=25) as r:
                d = json.load(r)
            _last[0] = time.time()
            return d
        except Exception as e:
            _last[0] = time.time()
            if a == 2:
                print('fail', (params.get('list') or params.get('titles') or params.get('page')), e, file=sys.stderr)
                return {}
            time.sleep(3 * (a + 1))


def page_links(page):
    d = api({'action': 'parse', 'page': page, 'prop': 'links', 'redirects': '1'})
    return [l['title'] for l in d.get('parse', {}).get('links', []) if l.get('ns') == 0]


def members(cat, depth=0, seen=None, out=None, roots=()):
    """ns=0 members of a category, plus cooking-relevant subcategories up to depth."""
    if seen is None:
        seen = set()
    if out is None:
        out = {}
    if cat in seen:
        return out
    seen.add(cat)
    cont = None
    while True:
        p = {'action': 'query', 'list': 'categorymembers', 'cmtitle': cat,
             'cmlimit': '500', 'cmprop': 'title|ns'}
        if cont:
            p['cmcontinue'] = cont
        d = api(p)
        for m in d.get('query', {}).get('categorymembers', []):
            if m['ns'] == 0:
                e = out.setdefault(m['title'], {'src': [], 'roots': []})
                if cat not in e['src']:
                    e['src'].append(cat)
                for r in roots:
                    if r not in e['roots']:
                        e['roots'].append(r)
            elif m['ns'] == 14 and depth > 0 and COOK_CAT.search(m['title']):
                members(m['title'], depth - 1, seen, out, roots)
        cont = d.get('continue', {}).get('cmcontinue')
        if not cont:
            break
    return out


COOK_CAT = re.compile(r'مكونات|خضار|خضر|فواكه|فاكهة|توابل|بهار|أعشاب|اعشاب|بقول|حبوب|مكسر|أجبان|جبن|ألبان|لحوم|أسماك|اسماك|بحري|زيوت|نشويات|مأكولات')

LISTS = [
    ('veg', 'قائمة الخضراوات'),
    ('veg', 'قائمة الفواكه'),
]
CATS = [
    ('veg', 'تصنيف:خضروات'),
    ('veg', 'تصنيف:فواكه'),
    ('spice', 'تصنيف:توابل'),
    ('spice', 'تصنيف:أعشاب'),
    ('carb', 'تصنيف:بقوليات'),
    ('carb', 'تصنيف:حبوب'),
    ('pantry', 'تصنيف:مكسرات'),
    ('dairy', 'تصنيف:أجبان'),
    ('protein', 'تصنيف:لحوم'),
    ('protein', 'تصنيف:أسماك صالحة للأكل'),
    ('protein', 'تصنيف:مأكولات بحرية'),
    ('pantry', 'تصنيف:زيوت الطعام'),
    ('pantry', 'تصنيف:مكونات الطعام'),
]

state = {'titles': {}, 'done': []}
if os.path.exists(WIKI_OUT):
    try:
        state = json.load(open(WIKI_OUT, encoding='utf-8'))
    except Exception:
        pass
t = state['titles']

start = time.time()
budget = 90.0
for i, a in enumerate(sys.argv):
    if a == '--budget':
        budget = float(sys.argv[i + 1])


def add(title, root, src):
    e = t.setdefault(title, {'src': [], 'roots': []})
    if src not in e['src']:
        e['src'].append(src)
    if root not in e['roots']:
        e['roots'].append(root)


for root, page in LISTS:
    key = 'list:' + page
    if key in state['done'] or time.time() - start > budget:
        continue
    for link in page_links(page):
        add(link, root, key)
    state['done'].append(key)
    json.dump(state, open(WIKI_OUT, 'w', encoding='utf-8'), ensure_ascii=False)

for root, cat in CATS:
    if cat in state['done'] or time.time() - start > budget:
        continue
    got = members(cat, depth=1, roots=(root,))
    for title, e in got.items():
        add(title, root, cat)
    state['done'].append(cat)
    json.dump(state, open(WIKI_OUT, 'w', encoding='utf-8'), ensure_ascii=False)

json.dump(state, open(WIKI_OUT, 'w', encoding='utf-8'), ensure_ascii=False)
print('done=%d titles=%d remaining=%d' % (len(state['done']), len(t), len(LISTS) + len(CATS) - len(state['done'])))
