const fs=require('fs'), path=require('path');
const cat = fs.readFileSync('/tmp/lib/catalog.js','utf8');
const sandbox={};
eval(cat);
const names=new Set(ING.map(i=>i.n));
const BAD=['خنزير','لحم مقدد','بيكون','نبيت','خمور','نبيذ','بيرة','سلامي خنزير','جبنة زرقاء','ببروني','بيبروني'];
const files=fs.readdirSync('/tmp/lib/batches').filter(f=>f.endsWith('.json')).sort();
let all=[], errs=[], unknown={};
for(const f of files){
  let arr;
  try{ arr=JSON.parse(fs.readFileSync('/tmp/lib/batches/'+f,'utf8')); }catch(e){ errs.push(f+': JSON parse error '+e.message); continue; }
  arr.forEach((d,i)=>{
    const tag=f+'#'+i+' '+(d.n||'?');
    if(!d.n||!d.e||!d.c||!d.k) errs.push(tag+': missing n/e/c/k');
    if(typeof d.t!=='number'||typeof d.s!=='number'||![1,2,3].includes(d.d)) errs.push(tag+': bad t/s/d');
    if(!Array.isArray(d.ing)||d.ing.length<2) errs.push(tag+': bad ing');
    if(!Array.isArray(d.steps)||d.steps.length<3||d.steps.length>7) errs.push(tag+': steps '+((d.steps||[]).length));
    const blob=JSON.stringify(d);
    const vals=JSON.stringify(Object.values(d));
    if(/[A-Za-z\u0E00-\u0E7F]/.test(vals)) errs.push(tag+': non-arabic chars');
    BAD.forEach(w=>{ if(blob.includes(w)) errs.push(tag+': forbidden '+w); });
    (d.ing||[]).forEach(p=>{ if(!names.has(p[0])){ unknown[p[0]]=(unknown[p[0]]||0)+1; } });
  });
  all=all.concat(arr);
}
const seen=new Map();
all.forEach(d=>{ seen.set(d.n,(seen.get(d.n)||0)+1); });
const dups=[...seen.entries()].filter(([n,c])=>c>1).map(([n,c])=>n+'×'+c);
const unk=[...Object.entries(unknown)].sort((a,b)=>b[1]-a[1]);
console.log('files',files.length,'dishes',all.length);
console.log('errors',errs.length); errs.slice(0,20).forEach(e=>console.log('  !',e));
console.log('duplicate names',dups.length, dups.slice(0,15).join(' | '));
console.log('unknown ingredients',unk.length, unk.slice(0,40).map(x=>x[0]+'('+x[1]+')').join(', '));
const byC={}; all.forEach(d=>byC[d.c]=(byC[d.c]||0)+1); console.log('by cuisine', JSON.stringify(byC));
