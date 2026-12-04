const fs=require('fs');let bad=0,tot=0;const out=[];
for(const f of fs.readdirSync('batches').sort()){JSON.parse(fs.readFileSync('batches/'+f)).forEach(d=>{tot++;const w=d.steps.map(s=>s.trim().split(/\s+/).length);const len=d.steps.join(' ').length;if(w.some(x=>x<2)||len<75){bad++;out.push(f.slice(0,3)+' '+d.n)}})}
console.log('bad',bad,'of',tot);if(process.argv[2])console.log(out.join('\n'));
