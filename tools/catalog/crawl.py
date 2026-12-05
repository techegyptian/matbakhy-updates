"""Crawl Arabic Wikipedia food category trees to seed the ingredient catalog.

Public, Arabic-native source. Saves {title: [roots]} to /tmp/ing_crawl.json.
"""
import json, time, urllib.parse, urllib.request, sys

API = 'https://ar.wikipedia.org/w/api.php'
UA = 'matbakhy-build/1.0 (offline cookbook ingredient catalog)'
cache = {}


def api(params):
    key = json.dumps(params, sort_keys=True, ensure_ascii=False)
    if key in cache:
        return cache[key]
    params = dict(params)
    params['format'] = 'json'
    params['formatversion'] = '2'
    url = API + '?' + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={'User-Agent': UA})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=25) as r:
                data = json.load(r)
            cache[key] = data
            time.sleep(0.12)
            return data
        except Exception as e:
            if attempt == 2:
                print('api failed', params, e, file=sys.stderr)
                return {}
            time.sleep(1.5)


def find_category(term):
    """Best category page title for an Arabic term."""
    d = api({'action': 'query', 'list': 'search', 'srsearch': term,
             'srnamespace': '14', 'srlimit': '5'})
    hits = d.get('query', {}).get('search', [])
    return [h['title'] for h in hits]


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
        if not cont or len(out) >= 1200:
            break
    return out


SEEDS = [
    ('veg', ['خضروات', 'خضراوات', 'فواكه', 'فاكهة']),
    ('spice', ['توابل', 'بهارات', 'أعشاب', 'اعشاب']),
    ('carb', ['بقوليات', 'حبوب', 'حبوب غذائية']),
    ('protein', ['لحوم', 'أسماك', 'اسماك', 'دواجن']),
    ('dairy', ['أجبان', 'اجبان', 'ألبان', 'منتجات ألبان']),
    ('pantry', ['مكسرات', 'مكونات الطعام', 'منتجات غذائية', 'مشروبات']),
]

titles = {}
seen_cats = set()
queue = []

for root, terms in SEEDS:
    for t in terms:
        for c in find_category(t)[:2]:
            if c not in seen_cats:
                seen_cats.add(c)
                queue.append((c, root, 0))
print('seed categories:', len(queue), file=sys.stderr)

while queue and len(seen_cats) < 320:
    cat, root, depth = queue.pop(0)
    ms = members(cat)
    for title, ns in ms:
        if ns == 0:
            titles.setdefault(title, [])
            if root not in titles[title]:
                titles[title].append(root)
        elif ns == 14 and depth < 2 and title not in seen_cats:
            low = title
            if any(b in low for b in ['قائمة', 'قوائم', 'بوابة', 'تصنيفات']):
                continue
            seen_cats.add(low)
            queue.append((low, root, depth + 1))

print('categories:', len(seen_cats), 'titles:', len(titles), file=sys.stderr)
json.dump(titles, open('/tmp/ing_crawl.json', 'w', encoding='utf-8'), ensure_ascii=False)
print('saved', len(titles))
