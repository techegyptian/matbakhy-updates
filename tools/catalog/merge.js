// Merge curated extra ingredients into the app's ING source.
// reads /tmp/lib/catalog.js (JS literal), data/extra_*.json, writes both copies.
const fs = require('fs');
const path = require('path');
const SRC = '/tmp/lib/catalog.js';
const REPO = '/tmp/mb/catalog.js';
const DATA = path.join(__dirname, 'data');

const DIAC = /[\u064B-\u0652\u0670\u0640]/g;
const FORBIDDEN = ['خنزير', 'بيكون', 'ببروني', 'بيبروني', 'بيرة', 'نبيذ', 'خمور', 'سلامي خنزير', 'لحم مقدد'];
const DEF = {veg: '🥬', protein: '🍗', dairy: '🧀', carb: '🍚', spice: '🌿', pantry: '🧂'};

function norm(s) {
  return s.trim().replace(DIAC, '')
    .replace(/[أإآ]/g, 'ا').replace(/ة/g, 'ه').replace(/ى/g, 'ي')
    .replace(/ؤ/g, 'و').replace(/ئ/g, 'ي').replace(/\s+/g, ' ');
}

const loadJS = p => new Function(fs.readFileSync(p, 'utf8') + '; return {CATS: CATS, ING: ING};')();
const src = loadJS(SRC);
const catsOut = src.CATS;
const ing = src.ING;
const ORIG = '/tmp/lib/catalog.orig.js';
const coreNames = new Set((fs.existsSync(ORIG) ? loadJS(ORIG).ING : ing).map(i => i.n));
for (const i of ing) { if (coreNames.has(i.n)) i.core = 1; else delete i.core; }
const before = ing.length;
const index = new Map(ing.map(i => [norm(i.n), i]));
let added = 0, mergedAlias = 0, skipped = 0;

for (const f of fs.readdirSync(DATA).filter(f => /^extra_.*\.json$/.test(f)).sort()) {
  const entries = JSON.parse(fs.readFileSync(path.join(DATA, f), 'utf8')).entries;
  for (const e of entries) {
    const n = (e.n || '').trim();
    if (!n || FORBIDDEN.some(b => n.includes(b))) { skipped++; continue; }
    const k = norm(n);
    const tgt = index.get(k);
    if (tgt) {
      for (const al of (e.a || [])) {
        if (!al) continue;
        const known = [tgt.n].concat(tgt.a || []).map(norm);
        if (!known.includes(norm(al))) { (tgt.a = tgt.a || []).push(al); mergedAlias++; }
      }
      continue;
    }
    const c = e.c || 'pantry';
    const entry = {n, e: e.e || DEF[c] || '🧂', c};
    const als = (e.a || []).filter(al => al && norm(al) !== k);
    if (als.length) entry.a = als;
    ing.push(entry); index.set(k, entry); added++;
  }
}

const out = ['/* مطبخي — كتالوج المكونات (مصدر الحقيقة) */',
  'var CATS = ' + JSON.stringify(catsOut) + ';',
  'var ING = ' + JSON.stringify(ing) + ';'];
for (const p of [SRC, REPO]) fs.writeFileSync(p, out.join('\n') + '\n');

const searchable = ing.reduce((s, i) => s + 1 + (i.a ? i.a.length : 0), 0);
const withA = ing.filter(i => i.a).length;
const by = {};
for (const i of ing) by[i.c] = (by[i.c] || 0) + 1;
console.log(`ingredients ${before} -> ${ing.length} (+${added})  with_aliases=${withA}  searchable_names=${searchable}  alias_merged=${mergedAlias}  skipped=${skipped}`);
console.log('by type', JSON.stringify(by));
