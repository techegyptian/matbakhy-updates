/* Functional test of the online-search UI with a stubbed Java bridge. */
const {JSDOM}=require('jsdom'), fs=require('fs');
const errs=[];
const html=fs.readFileSync('assets/index.html','utf8').replace(/<script[^>]*src=[^>]*><\/script>/g,'');
const dom=new JSDOM(html,{runScripts:'dangerously',url:'file:///android_asset/index.html',pretendToBeVisual:true});
const w=dom.window, d=w.document;
w.addEventListener('error',e=>errs.push('window error: '+e.message));
w.HTMLCanvasElement.prototype.getContext=function(){return {clearRect(){},fillRect(){},beginPath(){},arc(){},fill(){},createLinearGradient(){return{addColorStop(){}}},set fillStyle(v){},set globalAlpha(v){}};};

let searches=[], summaries=[];
w.MatbakhyOnline={
  search:function(q,id){ searches.push({q:q,id:id}); },
  summary:function(t,id){ summaries.push({t:t,id:id}); }
};
function load(f){const s=d.createElement('script');s.textContent=fs.readFileSync(f,'utf8');d.body.appendChild(s);}
load('assets/data.js'); load('assets/app.js');
d.dispatchEvent(new w.Event('DOMContentLoaded')); w.dispatchEvent(new w.Event('load'));

const R={}; let fails=0;
function ok(label,cond,detail){ if(cond){R[label]='ok';} else {fails++; R[label]='FAIL '+(detail||'');} }

// 1) local miss shows the online offer
w.go('recipes'); w.setDishQuery('نبق');
ok('local results for نبق are zero', d.getElementById('recipeList').querySelectorAll('.card').length===0, d.getElementById('recipeList').children.length);
ok('empty state mentions the internet', /النت/.test(d.getElementById('recipeList').textContent), d.getElementById('recipeList').textContent);
ok('online bar offers the search', d.getElementById('onlineBar').querySelectorAll('.online-btn').length===1, d.getElementById('onlineBar').innerHTML);

// 2) tapping it asks the bridge
d.getElementById('onlineBar').querySelector('.online-btn').click();
ok('bridge called with the query', searches.length===1 && searches[0].q==='نبق', JSON.stringify(searches));
ok('loading state shown', /بندوّر في النت/.test(d.getElementById('onlineBox').textContent), d.getElementById('onlineBox').textContent);

// 3) results arrive
w.__mbOnline(searches[0].id, JSON.stringify({status:'ok',source:'ar.wikipedia',results:[
  {t:'سدر',s:'السدر أو النبق (Ziziphus spina-christi)',u:'https://ar.wikipedia.org/wiki/سدر',src:'ويكيبيديا'},
  {t:'محمية نبق',s:'محمية طبيعية في مصر',u:'https://x',src:'ويكيبيديا'}
]}));
const cards=d.getElementById('onlineBox').querySelectorAll('.online-card');
ok('two result cards rendered', cards.length===2, cards.length);
ok('first card title', cards[0].querySelector('.online-title').textContent==='سدر', cards[0].textContent);
ok('source line rendered', /ويكيبيديا/.test(cards[0].querySelector('.online-src').textContent), cards[0].textContent);

// 4) opening a result fetches the summary
cards[0].click();
ok('sheet opened', d.getElementById('onlineSheet').classList.contains('on'), 'not on');
ok('sheet title set', d.getElementById('sheetTitle').textContent==='سدر', d.getElementById('sheetTitle').textContent);
ok('summary bridge called', summaries.length===1 && summaries[0].t==='سدر', JSON.stringify(summaries));
w.__mbSummary(summaries[0].id, JSON.stringify({status:'ok',title:'سدر',text:'النَّبْق أو السُّوَيِّد أو السدر هو جنس من النباتات يتبع الفصيلة السدرية.'}));
ok('summary text shown', /الفصيلة السدرية/.test(d.getElementById('sheetBody').textContent), d.getElementById('sheetBody').textContent);
w.closeOnlineSheet();
ok('sheet closed', !d.getElementById('onlineSheet').classList.contains('on'), 'still on');

// 5) failure states
w.setDishQuery('نبق2'); w.onlineSearch('نبق2'); const id3=w.state.online.reqId;
w.__mbOnline(id3, JSON.stringify({status:'offline'}));
ok('offline message', /النت مش متاح/.test(d.getElementById('onlineBox').textContent), d.getElementById('onlineBox').textContent);
w.setDishQuery('نبق3'); w.onlineSearch('نبق3'); const id4=w.state.online.reqId;
w.__mbOnline(id4, JSON.stringify({status:'empty'}));
ok('empty message', /مفيش نتايج/.test(d.getElementById('onlineBox').textContent), d.getElementById('onlineBox').textContent);
w.setDishQuery('نبق4'); w.onlineSearch('نبق4'); const id5=w.state.online.reqId;
w.__mbOnline(id5, JSON.stringify({status:'busy'}));
ok('busy message', /مشغول/.test(d.getElementById('onlineBox').textContent), d.getElementById('onlineBox').textContent);

// 6) stale responses are ignored
const before=d.getElementById('onlineBox').textContent;
w.__mbOnline('999999', JSON.stringify({status:'ok',results:[{t:'قديم',s:'x',u:'y',src:'z'}]}));
ok('stale response ignored', d.getElementById('onlineBox').textContent===before, 'changed');

// 7) html in results is escaped, never injected
w.setDishQuery('نبق5'); w.onlineSearch('نبق5'); const id6=w.state.online.reqId;
w.__mbOnline(id6, JSON.stringify({status:'ok',source:'x',results:[{t:'<img src=x onerror=alert(1)>',s:'<b>bold</b>',u:'https://x',src:'s'}]}));
ok('no injected img element', d.getElementById('onlineBox').querySelectorAll('img').length===0, 'img present');
ok('markup shown as text', d.getElementById('onlineBox').textContent.indexOf('<img')>=0, 'not escaped');

// 8) cache: same query twice does not hit the bridge again
const n=searches.length;
w.onlineSearch('نبق');
ok('cache hit, no second request', searches.length===n, 'called again');

// 9) local library untouched by online code
w.setDishQuery('كشري');
ok('local dishes still searchable', d.getElementById('recipeList').children.length>0, 'zero');
ok('local ingredient grid intact', d.getElementById('ingGrid').children.length>300, d.getElementById('ingGrid').children.length);

console.log(JSON.stringify(R,null,1));
console.log('ERRORS',errs.length,errs.slice(0,5),'FAILS',fails);
process.exit(fails?1:0);
