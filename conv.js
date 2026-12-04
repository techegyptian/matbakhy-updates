const fs=require('fs');
const f=process.argv[2], out=process.argv[3];
const arr=fs.readFileSync(f,'utf8').split('\n').filter(l=>l.trim()&&!l.startsWith('#')).map((l,i)=>{
  const p=l.split('|'); if(p.length!==9){console.error('bad line',i+1,l.slice(0,40),p.length);process.exit(1);}
  return {n:p[0].trim(),e:p[1].trim(),c:p[2].trim(),k:p[3].trim(),t:+p[4],s:+p[5],d:+p[6],
   ing:p[7].split(';').map(x=>x.split(':').map(y=>y.trim())),steps:p[8].split('/').map(x=>x.trim()).filter(Boolean)};
});
const ex=new Set();fs.readdirSync('batches').filter(x=>x.endsWith('.json')&&('batches/'+x)!==out).forEach(x=>JSON.parse(fs.readFileSync('batches/'+x,'utf8')).forEach(d=>ex.add(d.n)));
const seen=new Set();const before=arr.length;const arr2=arr.filter(d=>{if(ex.has(d.n)||seen.has(d.n)){console.error('DROP',d.n);return false}seen.add(d.n);return true});arr.length=0;arr2.forEach(d=>arr.push(d));
const thin=arr.filter(d=>{const w=d.steps.map(x=>x.split(/\s+/).length);return w.some(x=>x<2)||d.steps.join(" ").length<70});if(thin.length){console.error('THIN '+thin.length+': '+thin.map(d=>d.n).join('،'));process.exit(2)}
fs.writeFileSync(out,JSON.stringify(arr,null,0));console.log(arr.length);
