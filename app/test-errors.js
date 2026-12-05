// Online-search failure classification: every status must produce its own message plus a تفاصيل line.
const fs=require('fs');
const {JSDOM}=require('jsdom');
const dom=new JSDOM(fs.readFileSync('assets/index.html','utf8'),{runScripts:'outside-only',pretendToBeVisual:true,url:'file:///android_asset/index.html'});
const w=dom.window,d=w.document;
['assets/data.js','assets/app.js'].forEach(f=>w.eval(fs.readFileSync(f,'utf8')));
let fails=[];
const cases={
  offline:'بيانات الموبايل',
  timeout:'اتأخر في الرد',
  dns:'اسم الموقع',
  tls:'الاتصال المشفر',
  blocked:'رفض الطلب',
  http:'رد بخطأ',
  parse:'شكل غير متوقع'
};
w.eval("state.dishQ='نبق'; onlineSearch('نبق');");
for(const st of Object.keys(cases)){
  w.eval(`window.__mbOnline('1', JSON.stringify({status:'${st}',source:'',detail:'HTTP 403 من ar.wikipedia.org',results:[]}))`);
  const html=d.getElementById('onlineBox').innerHTML;
  if(!html.includes(cases[st])) fails.push(st+': message missing');
  if(!html.includes('تفاصيل')) fails.push(st+': detail line missing');
  if(st!=='offline' && html.includes('بيانات الموبايل')) fails.push(st+': fell back to the offline message');
}
// ok path still renders results and the license
w.eval("window.__mbOnline('1', JSON.stringify({status:'ok',source:'ar.wikipedia.org',detail:'',results:[{t:'سدر',s:'النبق',u:'https://ar.wikipedia.org/wiki/%D8%B3%D8%AF%D8%B1',src:'ويكيبيديا'}]}))");
const ok=d.getElementById('onlineBox').innerHTML;
if(!ok.includes('CC BY-SA 4.0')) fails.push('ok: license missing');
if(!ok.includes('ar.wikipedia.org/wiki/')) fails.push('ok: article link missing');
console.log('error-classification FAILS', fails.length, fails.join(' || '));
