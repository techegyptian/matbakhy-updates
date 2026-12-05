import urllib.parse, urllib.request, json, sys

def sparql(q, timeout=90):
    url = 'https://query.wikidata.org/sparql?format=json&query=' + urllib.parse.quote(q)
    req = urllib.request.Request(url, headers={
        'User-Agent': 'matbakhy-build/1.0 (ingredient catalog)',
        'Accept': 'application/sparql-results+json'})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.load(r)['results']['bindings']

q = open('/tmp/q2.rq').read()
rows = sparql(q)
print('rows', len(rows))
for r in rows[:12]:
    print(r['item']['value'].split('/')[-1], '|', r.get('itemLabel', {}).get('value'), '|', r.get('clsLabel', {}).get('value'))

countq = 'SELECT (COUNT(DISTINCT ?item) AS ?c) WHERE { VALUES ?root { wd:Q25403900 wd:Q11004 wd:Q3314483 wd:Q42527 } ?item wdt:P31/wdt:P279* ?root . }'
rows2 = sparql(countq)
print('total typed items:', rows2[0]['c']['value'])
