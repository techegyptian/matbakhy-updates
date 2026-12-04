const {JSDOM}=require('jsdom'), fs=require('fs'), path=require('path');
const errs=[];
const html=fs.readFileSync('assets/index.html','utf8').replace(/<script[^>]*src=[^>]*><\/script>/g,'');
const dom=new JSDOM(html,{runScripts:'dangerously',url:'file:///android_asset/index.html',pretendToBeVisual:true});
const w=dom.window;
w.addEventListener('error',e=>errs.push('window error: '+e.message));
const vc=w.document.createElement('canvas').getContext ? null : null;
w.HTMLCanvasElement.prototype.getContext=function(){return {clearRect(){},fillRect(){},beginPath(){},arc(){},fill(){},createLinearGradient(){return{addColorStop(){}}},set fillStyle(v){},set globalAlpha(v){}};};
function load(f){const s=w.document.createElement('script');s.textContent=fs.readFileSync(f,'utf8');w.document.body.appendChild(s);}
try{
  load('assets/data.js');
  load('assets/app.js');
  w.document.dispatchEvent(new w.Event('DOMContentLoaded'));
  w.dispatchEvent(new w.Event('load'));
}catch(e){errs.push('load: '+e.message);}
const R={};
try{ R.dishes=w.DISHES.length; R.cuisines=w.CUISINES.length; R.ings=w.ING.length;
  R.grid=w.document.getElementById('ingGrid').children.length;
  R.cats=w.document.getElementById('cats').children.length;
  R.day=w.document.getElementById('dayName').textContent;
  w.toggleIng('طماطم'); w.toggleIng('بصل'); w.toggleIng('بطاطس');
  R.count=w.document.getElementById('heroCount').textContent;
  w.findDishes();
  R.results=w.state.results.length;
  R.resTitle=w.document.getElementById('resTitle').textContent;
  R.resCards=w.document.getElementById('resList') ? w.document.getElementById('resList').children.length : -1;
  const first=w.state.results[0].d.id;
  w.openDish(first);
  R.dishName=w.document.getElementById('dishName').textContent;
  R.dishIngs=w.document.getElementById('dishIngs').children.length;
  R.dishSteps=w.document.getElementById('dishSteps').children.length;
  w.go('recipes');
  R.recCount=w.document.getElementById('recipeList').children.length; R.recLabel=w.document.getElementById('recCount').textContent;
  w.setCuisine(w.CUISINES[0]);
  R.recAfterCuisine=w.document.getElementById('recipeList').children.length; R.chips=w.document.getElementById('cuisineChips').children.length;
  w.setCuisine('all'); w.setDishQuery('كنافة');
  R.searchCount=w.document.getElementById('recipeList').children.length;
  w.setDishQuery('');
  w.go('me'); R.meOk=!!w.document.getElementById('screen-me');
  R.backHandled=w.appBack();
}catch(e){errs.push('run: '+e.message+' | '+e.stack.split('\n')[1]);}
console.log(JSON.stringify(R,null,1));
console.log('ERRORS',errs.length,errs.slice(0,5));
