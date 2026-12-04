// usage: node adding.js "name:emoji:cat" ...
const fs=require('fs');let s=fs.readFileSync('catalog.js','utf8');
const add=process.argv.slice(2).map(a=>{const [n,e,c]=a.split(':');return `,{n:'${n}',e:'${e}',c:'${c}'}`}).join('');
s=s.replace(/\n\];\s*$/, add+'\n];\n');fs.writeFileSync('catalog.js',s);
