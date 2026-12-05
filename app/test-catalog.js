// Catalog + attribution checks for v1.5. Run from /tmp/kitchen (jsdom lives here).
const fs=require('fs');
const {JSDOM}=require('jsdom');
const dom=new JSDOM(fs.readFileSync('assets/index.html','utf8'),{runScripts:'outside-only',pretendToBeVisual:true,url:'file:///android_asset/index.html'});
const w=dom.window, d=w.document;
['assets/data.js','assets/app.js'].forEach(f=>w.eval(fs.readFileSync(f,'utf8')));
const grid=()=>[...d.querySelectorAll('#ingGrid .chip')].map(c=>c.textContent.replace(/[^\u0621-\u064A ]/g,'').trim());
const search=q=>{const i=d.getElementById('ingSearch');i.value=q;i.dispatchEvent(new w.Event('input'));return grid();};
let fails=[];
const eq=(name,got,want)=>{const ok=JSON.stringify(got)===JSON.stringify(want);if(!ok)fails.push(name+' got '+JSON.stringify(got));return ok;};
eq('نبق resolves only to the fruit', search('نبق'), ['نبق']);
eq('سويد alias of نبق', search('سويد'), ['نبق']);
eq('سدر has its own entry', search('سدر').includes('سدر'), true);
eq('عنبر alias of عناب', search('عنبر'), ['عناب']);
eq('باميا alias of بامية', search('باميا').includes('بامية'), true);
eq('ملوخية', search('ملوخية').includes('ملوخية'), true);
// attribution on online results
w.eval("state.dishQ='نبق'; onlineSearch('نبق');");
w.eval("window.__mbOnline('1', JSON.stringify({status:'ok',source:'ويكيبيديا',results:[{t:'نبق',s:'النبق فاكهة',u:'https://ar.wikipedia.org/wiki/%D9%86%D8%A8%D9%82',src:'ويكيبيديا'}]}))");
const box=d.getElementById('onlineBox').innerHTML;
eq('online card links the article', /href="https:\/\/ar\.wikipedia\.org\/wiki\//.test(box), true);
eq('online card shows license', /CC BY-SA 4\.0/.test(box), true);
eq('license links to CC', /creativecommons\.org\/licenses\/by-sa\/4\.0/.test(box), true);
// summary sheet attribution
w.eval("openOnlineItem(0)");
w.eval("window.__mbSummary(String(state.sheetId), JSON.stringify({status:'ok',text:'النبق فاكهة من السدر.'}))");
const sb=d.getElementById('sheetBody').innerHTML;
eq('sheet links the article', /href="https:\/\/ar\.wikipedia\.org\/wiki\//.test(sb), true);
eq('sheet shows license', /CC BY-SA 4\.0/.test(sb), true);
console.log('catalog+attribution checks FAILS', fails.length, fails.join(' || '));
