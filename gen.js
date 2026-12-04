const fs=require('fs');
const sandbox={}; eval(fs.readFileSync('/tmp/lib/catalog.js','utf8'));
const CATMETA={veg:['خضار وفاكهة','🥬'],protein:['بروتين','🍗'],dairy:['ألبان','🧀'],carb:['نشويات','🍚'],spice:['بهارات','🧂'],pantry:['أساسيات المطبخ','🧂']};
const order=['veg','protein','dairy','carb','spice','pantry'];
const files=fs.readdirSync('/tmp/lib/batches').filter(f=>f.endsWith('.json')).sort();
let dishes=[]; let i=0;
const seen=new Set();
for(const f of files){
  const arr=JSON.parse(fs.readFileSync('/tmp/lib/batches/'+f,'utf8'));
  for(const d of arr){
    i++;
    const id='d'+i;
    const tags=[d.c];
    if(d.t<=25) tags.push('سريع');
    dishes.push({id,n:d.n,e:d.e,c:d.k,t:d.t,s:d.s,d:d.d,tags,ing:d.ing,steps:d.steps,cu:d.c});
  }
}
const out=[];
out.push('/* مطبخي — قاعدة بيانات المكونات والأكلات */');
out.push('var CATS = '+JSON.stringify(order.map(c=>({id:c,name:CATMETA[c][0],emoji:CATMETA[c][1]})))+';');
out.push('var ING = '+JSON.stringify(ING)+';');
out.push('var CUISINES = '+JSON.stringify([...new Set(dishes.map(d=>d.cu))])+';');
out.push('var DISHES = [');
out.push(dishes.map(d=>JSON.stringify(d)).join(',\n'));
out.push('];');
fs.writeFileSync('/tmp/kitchen/assets/data.js', out.join('\n'));
console.log('dishes',dishes.length,'bytes',fs.statSync('/tmp/kitchen/assets/data.js').size,'cuisines',[...new Set(dishes.map(d=>d.cu))].length);
