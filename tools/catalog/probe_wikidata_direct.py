import json, urllib.parse, urllib.request

Q = """SELECT ?item ?itemLabel ?clsLabel WHERE {
  VALUES ?cls { wd:Q11004 wd:Q3314483 wd:Q42527 wd:Q207123 wd:Q1364 wd:Q10990 wd:Q152
                wd:Q185217 wd:Q2596997 wd:Q11575 wd:Q2095 wd:Q25403900 wd:Q1235090 wd:Q128570 }
  ?item wdt:P31 ?cls .
  SERVICE wikibase:label { bd:serviceParam wikibase:language "ar,en". }
}
LIMIT 3000"""


def sparql(q, timeout=100):
    url = 'https://query.wikidata.org/sparql?format=json&query=' + urllib.parse.quote(q)
    req = urllib.request.Request(url, headers={
        'User-Agent': 'matbakhy-build/1.0 (offline cookbook ingredient catalog)',
        'Accept': 'application/sparql-results+json'})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.load(r)['results']['bindings']


rows = sparql(Q)
print('rows', len(rows))
ar = [r for r in rows if r.get('itemLabel', {}).get('value') and any('\u0600' <= c <= '\u06ff' for c in r['itemLabel']['value'])]
print('with arabic label', len(ar))
seen = set()
for r in ar[:25]:
    t = r['itemLabel']['value']
    if t in seen:
        continue
    seen.add(t)
    print('  ', r['item']['value'].split('/')[-1], '|', t, '|', r.get('clsLabel', {}).get('value'))
