/* مطبخي — منطق التطبيق */
var LS_KEY = 'matbakhy.v1';
var ONLINE_ENABLED = true; /* البحث في النت — شغّال */
var REC_PAGE = 40;
var state = {
  have: [],
  favs: [],
  cooked: [],
  pantry: true,
  screen: 'home',
  cat: 'all',
  q: '',
  results: [],
  filter: 'all',
  dish: null,
  step: 0,
  prev: 'home'
};

/* ---------- helpers ---------- */
function save(){
  try{
    localStorage.setItem(LS_KEY, JSON.stringify({
      have: state.have, favs: state.favs, cooked: state.cooked, pantry: state.pantry
    }));
  }catch(e){}
}
function load(){
  try{
    var raw = localStorage.getItem(LS_KEY);
    if(!raw) return;
    var o = JSON.parse(raw);
    state.have = o.have || [];
    state.favs = o.favs || [];
    state.cooked = o.cooked || [];
    state.pantry = o.pantry !== false;
  }catch(e){}
}
function norm(s){
  return (s||'').toString()
    .replace(/[\u064B-\u0652\u0670\u0640]/g,'')
    .replace(/[أإآٱ]/g,'ا')
    .replace(/ى/g,'ي')
    .replace(/ة/g,'ه')
    .replace(/\s+/g,' ')
    .trim();
}
function ingInfo(name){
  for(var i=0;i<ING.length;i++) if(ING[i].n === name) return ING[i];
  return {n:name, e:'🍽️', c:'pantry'};
}
function isPantryName(name){ return ingInfo(name).c === 'pantry'; }
function effHave(){
  var s = {};
  for(var i=0;i<state.have.length;i++) s[state.have[i]] = 1;
  if(state.pantry){
    for(var j=0;j<ING.length;j++) if(ING[j].c === 'pantry') s[ING[j].n] = 1;
  }
  return s;
}
function dishById(id){
  for(var i=0;i<DISHES.length;i++) if(DISHES[i].id === id) return DISHES[i];
  return null;
}
function matchOf(d){
  var have = effHave();
  var missing = [], got = [];
  for(var i=0;i<d.ing.length;i++){
    var n = d.ing[i][0];
    if(have[n]) got.push(n); else missing.push(n);
  }
  var pct = Math.round(got.length / d.ing.length * 100);
  return {missing:missing, got:got, pct:pct, full: missing.length === 0};
}
function diffLabel(d){ return d === 1 ? 'سهل' : (d === 2 ? 'متوسط' : 'محتاج شغل'); }
function timeLabel(t){ return t < 60 ? t + ' دقيقة' : Math.floor(t/60) + ' ساعة' + (t%60 ? ' و' + (t%60) + ' د' : ''); }
function buzz(ms){ try{ if(navigator.vibrate) navigator.vibrate(ms||12); }catch(e){} }

var toastTimer;
function toast(msg){
  var el = document.getElementById('toast');
  el.textContent = msg;
  el.classList.add('on');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(function(){ el.classList.remove('on'); }, 1900);
}

/* ---------- navigation ---------- */
function go(name){
  if(name === 'results' && !state.results.length && state.prev !== 'results'){ /* still fine */ }
  var screens = document.querySelectorAll('.screen');
  for(var i=0;i<screens.length;i++) screens[i].classList.remove('active');
  var el = document.getElementById('screen-' + name);
  if(el){ el.classList.add('active'); window.scrollTo(0,0); }
  state.screen = name;

  var tabs = document.querySelectorAll('#tabbar .tab');
  for(var t=0;t<tabs.length;t++){
    tabs[t].classList.toggle('active', tabs[t].getAttribute('data-tab') === name);
  }
  var showTab = (name === 'home' || name === 'fav' || name === 'me' || name === 'recipes');
  document.getElementById('tabbar').style.display = showTab ? 'flex' : 'none';
  var btnGo = document.getElementById('btnGo');
  btnGo.style.display = (name === 'home') ? 'block' : 'none';

  if(name === 'fav') renderFav();
  if(name === 'me') renderMe();
  if(name === 'recipes') renderRecipes();
  if(name === 'results') renderResults();
}
window.appBack = function(){
  if(document.getElementById('cookmode').classList.contains('on')){ endCook(); return true; }
  if(state.screen === 'dish'){ go(state.prev || 'home'); return true; }
  if(state.screen !== 'home'){ go('home'); return true; }
  return false;
};

/* ---------- home ---------- */
function renderCats(){
  var box = document.getElementById('cats');
  var html = '<button class="cat' + (state.cat === 'all' ? ' on' : '') + '" onclick="setCat(\'all\')">كل حاجة</button>';
  for(var i=0;i<CATS.length;i++){
    var c = CATS[i];
    html += '<button class="cat' + (state.cat === c.id ? ' on' : '') + '" onclick="setCat(\'' + c.id + '\')">' + c.emoji + ' ' + c.name + '</button>';
  }
  box.innerHTML = html;
}
function setCat(id){ state.cat = id; renderCats(); renderGrid(); }

function renderGrid(){
  var box = document.getElementById('ingGrid');
  var q = norm(state.q);
  var hasCore = false;
  for(var c0=0;c0<ING.length;c0++){ if(ING[c0].core){ hasCore = true; break; } }
  var browsing = !q && !state.showAll && hasCore;
  var list = [];
  for(var i=0;i<ING.length;i++){
    var it = ING[i];
    if(state.cat !== 'all' && it.c !== state.cat) continue;
    if(browsing && !it.core) continue;
    if(q){
      var hit = norm(it.n).indexOf(q) !== -1;
      if(!hit && it.a){ for(var k=0;k<it.a.length;k++){ if(norm(it.a[k]).indexOf(q) !== -1){ hit = true; break; } } }
      if(!hit) continue;
    }
    list.push(it);
  }
  if(!list.length){
    var qq = (state.q || '').trim();
    box.innerHTML = '<div class="empty">مفيش مكوّن بالاسم ده 🤔<br>' +
      (ONLINE_ENABLED && qq.length >= 2
        ? '<button class="online-btn" onclick="searchIngredientOnline()">🌐 دوّر على «' + escHtml(qq) + '» في النت</button>'
        : 'جرّب كلمة تانية') + '</div>';
    return;
  }
  var html = '';
  for(var j=0;j<list.length;j++){
    var it2 = list[j];
    var on = state.have.indexOf(it2.n) !== -1;
    html += '<button class="chip' + (on ? ' on' : '') + '" onclick="toggleIng(\'' + it2.n + '\')">' +
            '<span class="ic">' + it2.e + '</span>' + it2.n + '</button>';
  }
  if(!q){
    html += '<div class="grid-more"><button onclick="toggleAllIngs()">' +
            (state.showAll ? 'رجّع المكونات الأساسية' : 'شوف كل المكونات (' + ING.length + ')') +
            '</button><div class="grid-hint">أو اكتب اسم المكوّن في البحث — بيدوّر في ' + ING.length + ' مكوّن بالاسم أو بالاسم التاني</div></div>';
  }
  box.innerHTML = html;
}
function toggleAllIngs(){
  state.showAll = !state.showAll;
  renderGrid();
}
function toggleIng(name){
  var i = state.have.indexOf(name);
  if(i === -1){ state.have.push(name); buzz(10); }
  else { state.have.splice(i,1); }
  save();
  renderGrid();
  updateCount();
}
function updateCount(){
  var el = document.getElementById('heroCount');
  var n = state.have.length;
  el.textContent = n ? (n + ' مكوّن مختار') : 'لسه مختارتش حاجة';
  el.classList.toggle('has', n > 0);
}
function renderDay(){
  var now = new Date();
  var seed = Math.floor((now - new Date(now.getFullYear(),0,0)) / 86400000);
  var pool = DISHES.filter(function(d){ return d.d <= 2; });
  var d = pool[seed % pool.length];
  window.__dayId = d.id;
  document.getElementById('dayEmoji').textContent = d.e;
  document.getElementById('dayName').textContent = d.n;
  document.getElementById('dayMeta').textContent = timeLabel(d.t) + ' · ' + diffLabel(d.d) + ' · ' + d.c;
  var h = now.getHours();
  var greet = h < 12 ? 'صباح الفل ☀️' : (h < 18 ? 'نهارك سعيد 🌤️' : 'مساء الفل 🌙');
  document.getElementById('hello').textContent = greet;
}

/* ---------- results ---------- */
function findDishes(){
  if(!state.have.length){
    toast('اختار مكوّن واحد على الأقل 🙏');
    buzz(30);
    return;
  }
  var scored = DISHES.map(function(d){
    var m = matchOf(d);
    return {d:d, m:m};
  }).filter(function(x){ return x.m.missing.length <= 3; });
  scored.sort(function(a,b){
    if(a.m.missing.length !== b.m.missing.length) return a.m.missing.length - b.m.missing.length;
    return b.m.pct - a.m.pct;
  });
  state.results = scored.slice(0, 20);
  state.filter = 'all';
  state.prev = 'home';
  go('results');
}
function setFilter(f){ state.filter = f; renderResults(); }

function renderResults(){
  var list = state.results.slice();
  if(state.filter === 'perfect') list = list.filter(function(x){ return x.m.full; });
  if(state.filter === 'fast') list = list.filter(function(x){ return x.d.t <= 25; });
  if(state.filter === 'sweet') list = list.filter(function(x){ return x.d.c === 'حلو'; });

  document.getElementById('resTitle').textContent = list.length
    ? 'لقيتلك ' + list.length + ' أكلة'
    : 'مفيش نتايج';

  var f = document.getElementById('resFilters');
  var fdefs = [['all','الكل'],['perfect','بمكوناتك كلها'],['fast','في نص ساعة'],['sweet','حلو']];
  var fh = '';
  for(var i=0;i<fdefs.length;i++){
    fh += '<button class="cat' + (state.filter === fdefs[i][0] ? ' on' : '') + '" onclick="setFilter(\'' + fdefs[i][0] + '\')">' + fdefs[i][1] + '</button>';
  }
  f.innerHTML = fh;

  var box = document.getElementById('resList');
  if(!list.length){
    box.innerHTML = '<div class="empty">مفيش أكلة بالمواصفات دي.<br>جرّب تشيل فلتر أو تختار مكونات تانية.</div>';
    return;
  }
  var html = '';
  for(var j=0;j<list.length;j++){
    var x = list[j], d = x.d, m = x.m;
    var miss = m.missing.length
      ? '<div class="card-miss">' + m.missing.slice(0,4).map(function(n){
          return '<span class="miss-chip">' + ingInfo(n).e + ' ' + n + '</span>';
        }).join('') + '</div>'
      : '<div class="card-miss"><span class="miss-chip ok-chip">كل المكونات موجودة ✓</span></div>';
    html += '<div class="card" style="animation-delay:' + (j * 55) + 'ms" onclick="openDish(\'' + d.id + '\')">' +
      '<div class="card-emoji">' + d.e + '</div>' +
      '<div class="card-main">' +
        '<div class="card-name">' + d.n + '</div>' +
        '<div class="card-meta"><span>⏱ ' + timeLabel(d.t) + '</span><span>👨‍🍳 ' + diffLabel(d.d) + '</span><span>' + d.c + '</span></div>' +
        miss +
      '</div>' +
      ringHtml(m.pct) +
    '</div>';
  }
  box.innerHTML = html;
}
function ringHtml(pct){
  var color = pct === 100 ? '#2E9E5B' : (pct >= 65 ? '#FF6B35' : '#B39C8D');
  var c = 2 * Math.PI * 20;
  var off = c - (c * pct / 100);
  return '<div class="ring">' +
    '<svg width="48" height="48"><circle cx="24" cy="24" r="20" fill="none" stroke="#F3E4D8" stroke-width="5"></circle>' +
    '<circle cx="24" cy="24" r="20" fill="none" stroke="' + color + '" stroke-width="5" stroke-linecap="round" ' +
    'stroke-dasharray="' + c.toFixed(1) + '" stroke-dashoffset="' + off.toFixed(1) + '" ' +
    'style="transition:stroke-dashoffset .8s ease"></circle></svg>' +
    '<div class="val" style="color:' + color + '">' + pct + '%</div></div>';
}

/* ---------- dish ---------- */
function openDish(id){
  var d = dishById(id);
  if(!d) return;
  state.dish = d;
  state.prev = state.screen === 'results' ? 'results' : (state.screen === 'fav' ? 'fav' : 'home');
  var m = matchOf(d);
  var have = effHave();

  document.getElementById('dishEmoji').textContent = d.e;
  document.getElementById('dishName').textContent = d.n;
  document.getElementById('dishMeta').innerHTML =
    '<span>⏱ ' + timeLabel(d.t) + '</span><span>👨‍🍳 ' + diffLabel(d.d) + '</span><span>🍽 تكفي ' + d.s + '</span>';
  document.getElementById('dishTags').innerHTML = d.tags.map(function(t){ return '<span class="tag">' + t + '</span>'; }).join('');

  var hint = m.missing.length
    ? 'ناقصك ' + m.missing.length + ' (' + m.missing.slice(0,3).join('، ') + ')'
    : 'كل المكونات موجودة ✓';
  document.getElementById('ingHint').textContent = hint;

  document.getElementById('dishIngs').innerHTML = d.ing.map(function(pair){
    var n = pair[0], q = pair[1];
    var has = !!have[n];
    return '<li class="' + (has ? 'have' : 'miss') + '"><span class="dot"></span>' +
      ingInfo(n).e + ' ' + n + '<span class="qty">' + q + '</span></li>';
  }).join('');

  document.getElementById('dishSteps').innerHTML = d.steps.map(function(s, i){
    return '<li style="animation-delay:' + (i * 70) + 'ms">' + s + '</li>';
  }).join('');

  document.getElementById('dishTip').textContent = d.tip || '';

  var fav = state.favs.indexOf(d.id) !== -1;
  var fb = document.getElementById('dishFav');
  fb.textContent = fav ? '❤️' : '🤍';
  fb.classList.toggle('on', fav);

  go('dish');
}

function toggleFav(){
  var id = state.dish.id;
  var i = state.favs.indexOf(id);
  var fb = document.getElementById('dishFav');
  if(i === -1){
    state.favs.push(id);
    fb.textContent = '❤️'; fb.classList.add('on');
    toast('اتضافت للمفضلة ❤️');
    buzz(15);
    confetti();
  } else {
    state.favs.splice(i,1);
    fb.textContent = '🤍'; fb.classList.remove('on');
    toast('اتشالت من المفضلة');
  }
  save();
}

/* ---------- favourites ---------- */
function renderFav(){
  var box = document.getElementById('favList');
  if(!state.favs.length){
    box.innerHTML = '<div class="empty">لسه مفيش حاجة في المفضلة.<br>دوس ♡ على أي أكلة تعجبك.</div>';
    return;
  }
  var html = '';
  state.favs.forEach(function(id, j){
    var d = dishById(id);
    if(!d) return;
    var m = matchOf(d);
    html += '<div class="card" style="animation-delay:' + (j*55) + 'ms" onclick="openDish(\'' + d.id + '\')">' +
      '<div class="card-emoji">' + d.e + '</div>' +
      '<div class="card-main"><div class="card-name">' + d.n + '</div>' +
      '<div class="card-meta"><span>⏱ ' + timeLabel(d.t) + '</span><span>👨‍🍳 ' + diffLabel(d.d) + '</span></div>' +
      (m.missing.length ? '<div class="card-miss">' + m.missing.slice(0,3).map(function(n){ return '<span class="miss-chip">' + n + '</span>'; }).join('') + '</div>' : '') +
      '</div>' + ringHtml(m.pct) + '</div>';
  });
  box.innerHTML = html;
}

/* ---------- me ---------- */
function renderMe(){
  document.getElementById('statCooked').textContent = state.cooked.length;
  document.getElementById('statFav').textContent = state.favs.length;
  var sw = document.getElementById('pantrySwitch');
  sw.classList.toggle('on', state.pantry);
}
function togglePantry(){
  state.pantry = !state.pantry;
  save(); renderMe();
  toast(state.pantry ? 'هنحسب أساسيات المطبخ موجودة' : 'هنحسب المكونات اللي اختارتها بس');
}
function clearAll(){
  state.have = [];
  save(); renderGrid(); updateCount();
  toast('اتمسحت اختياراتك');
}

/* ---------- cooking mode ---------- */
function startCook(){
  if(!state.dish) return;
  state.step = 0;
  document.getElementById('cookName').textContent = state.dish.n;
  document.getElementById('cookmode').classList.add('on');
  paintCook();
}
function paintCook(){
  var d = state.dish;
  var i = state.step;
  document.getElementById('cookCount').textContent = (i+1) + '/' + d.steps.length;
  document.getElementById('cookStepNum').textContent = (i+1);
  document.getElementById('cookStepTxt').textContent = d.steps[i];
  document.getElementById('cookBar').style.width = (((i+1) / d.steps.length) * 100) + '%';
  var card = document.getElementById('cookCard');
  card.classList.remove('in');
  void card.offsetWidth;
  card.classList.add('in');
  document.getElementById('cookPrev').disabled = i === 0;
  document.getElementById('cookNext').textContent = (i === d.steps.length - 1) ? 'خلصت 🎉' : 'اللي بعده';
}
function cookNav(dir){
  var d = state.dish;
  var next = state.step + dir;
  if(next < 0) return;
  if(next >= d.steps.length){
    if(state.cooked.indexOf(d.id) === -1){ state.cooked.push(d.id); save(); }
    endCook();
    toast('ألف هنا ❤️');
    confetti();
    buzz(20);
    return;
  }
  state.step = next;
  buzz(8);
  paintCook();
}
function endCook(){
  document.getElementById('cookmode').classList.remove('on');
}

/* ---------- confetti ---------- */
function confetti(){
  var cv = document.getElementById('confetti');
  var ctx = cv.getContext('2d');
  var w = cv.width = window.innerWidth, h = cv.height = window.innerHeight;
  cv.style.display = 'block';
  var colors = ['#FF6B35','#FFA23A','#F2B233','#2E9E5B','#FF4E2F','#FFD166'];
  var parts = [];
  for(var i=0;i<70;i++){
    parts.push({
      x: w/2 + (Math.random()-0.5)*140,
      y: h*0.42,
      vx: (Math.random()-0.5)*9,
      vy: -Math.random()*10 - 4,
      s: 4 + Math.random()*6,
      c: colors[Math.floor(Math.random()*colors.length)],
      r: Math.random()*Math.PI,
      vr: (Math.random()-0.5)*0.3
    });
  }
  var t0 = Date.now();
  function frame(){
    var el = Date.now() - t0;
    ctx.clearRect(0,0,w,h);
    for(var i=0;i<parts.length;i++){
      var p = parts[i];
      p.vy += 0.35; p.x += p.vx; p.y += p.vy; p.r += p.vr;
      ctx.save(); ctx.translate(p.x,p.y); ctx.rotate(p.r);
      ctx.globalAlpha = Math.max(0, 1 - el/1500);
      ctx.fillStyle = p.c; ctx.fillRect(-p.s/2,-p.s/2,p.s,p.s*0.6);
      ctx.restore();
    }
    if(el < 1500) requestAnimationFrame(frame);
    else { ctx.clearRect(0,0,w,h); cv.style.display = 'none'; }
  }
  frame();
}

/* ---------- boot ---------- */
(function init(){
  load();
  renderCats();
  renderGrid();
  updateCount();
  renderDay();
  document.getElementById('ingSearch').addEventListener('input', function(e){
    state.q = e.target.value; renderGrid();
  });
  document.getElementById('tabbar').style.display = 'flex';
  setTimeout(function(){ document.getElementById('splash').classList.add('hide'); }, 1150);
})();

/* ---------- كل الأكلات ---------- */
state.cuisine = 'all';
state.dishQ = '';
state.recLimit = REC_PAGE;

/* الأكلة بتتلاقى باسمها أو بأي اسم تاني الناس بتقوله (زي «هوت شوكلت» لـ«شوكولاتة ساخنة») */
function dishHit(d, q){
  if(!q) return true;
  if(norm(d.n).indexOf(q) >= 0) return true;
  var al = d.al;
  if(al) for(var k=0;k<al.length;k++) if(norm(al[k]).indexOf(q) >= 0) return true;
  return false;
}
function recFiltered(){
  var q = norm(state.dishQ);
  var out = [];
  for(var i=0;i<DISHES.length;i++){
    var d = DISHES[i];
    if(state.cuisine !== 'all' && d.cu !== state.cuisine) continue;
    if(!dishHit(d, q)) continue;
    out.push(d);
  }
  return out;
}
function renderCuisineChips(){
  var box = document.getElementById('cuisineChips');
  if(!box) return;
  var counts = {};
  for(var i=0;i<DISHES.length;i++) counts[DISHES[i].cu] = (counts[DISHES[i].cu]||0)+1;
  var html = '<button class="cat' + (state.cuisine === 'all' ? ' on' : '') + '" onclick="setCuisine(\'all\')">الكل</button>';
  var list = CUISINES.slice().sort(function(a,b){ return counts[b]-counts[a]; });
  for(var j=0;j<list.length;j++){
    var c = list[j];
    html += '<button class="cat' + (state.cuisine === c ? ' on' : '') + '" onclick="setCuisine(\'' + c + '\')">' + c + ' <span class="cnt">' + counts[c] + '</span></button>';
  }
  box.innerHTML = html;
}
function setCuisine(c){ state.cuisine = c; state.recLimit = REC_PAGE; buzz(8); renderRecipes(); }
function setDishQuery(v){ state.dishQ = v || ''; state.recLimit = REC_PAGE; renderRecipes(); }
function moreRecipes(){ state.recLimit += REC_PAGE; renderRecipes(); }
function surpriseMe(){
  var d = DISHES[Math.floor(Math.random()*DISHES.length)];
  buzz(14);
  openDish(d.id);
}
function recipeCard(d, idx){
  var m = matchOf(d);
  return '<div class="card" style="animation-delay:' + Math.min(idx,8) * 45 + 'ms" onclick="openDish(\'' + d.id + '\')">' +
    '<div class="card-emoji">' + d.e + '</div>' +
    '<div class="card-main">' +
      '<div class="card-name">' + d.n + '</div>' +
      '<div class="card-meta"><span>⏱ ' + timeLabel(d.t) + '</span><span>👨‍🍳 ' + diffLabel(d.d) + '</span><span>' + d.cu + '</span></div>' +
    '</div>' + ringHtml(m.pct) + '</div>';
}
function renderRecipes(){
  renderCuisineChips();
  var all = recFiltered();
  var cnt = document.getElementById('recCount');
  if(cnt) cnt.textContent = DISHES.length + ' أكلة جاهزة على الطبخ';
  var box = document.getElementById('recipeList');
  if(!all.length){
    var qq2 = (state.dishQ || '').trim();
    box.innerHTML = '<div class="empty">مفيش «' + escHtml(qq2 || 'كده') + '» في المكتبة.<br>' +
      (ONLINE_ENABLED && qq2.length >= 2 ? 'بس ممكن ندوّر عليها في النت' : 'جرّب كلمة تانية') + '</div>';
    document.getElementById('moreBtn').style.display = 'none';
    renderOnline();
    return;
  }
  var show = all.slice(0, state.recLimit);
  var html = '';
  for(var i=0;i<show.length;i++) html += recipeCard(show[i], i);
  box.innerHTML = html;
  var more = document.getElementById('moreBtn');
  more.style.display = all.length > show.length ? 'block' : 'none';
  more.textContent = 'شوف أكتر (' + (all.length - show.length) + ')';
  renderOnline();
}
window.addEventListener('load', function(){
  var el = document.getElementById('statDishes');
  if(el) el.textContent = DISHES.length;
  var ob = document.getElementById('btnOnline');
  if(ob && ONLINE_ENABLED) ob.style.display = 'block';
});

/* ---------- البحث في النت ---------- */
state.online = { q: '', status: '', items: [], src: '', detail: '', loading: false, reqId: 0 };
state.recipes = { q: '', status: '', items: [], src: '', detail: '', loading: false, reqId: 0 };
state.otab = 'recipes';
var onlineCache = {};
var recipeCache = {};
var onlineSeq = 0;
var recipeSeq = 0;
state.sheetSeq = 0;
state.sheetId = '0';
state.sheetIdx = -1;

function escHtml(s){
  return String(s == null ? '' : s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

var ONLINE_MSG = {
  offline: 'النت مش متاح دلوقتي. اتأكد إن بيانات الموبايل شغالة وجرّب تاني.',
  timeout: 'السيرفر اتأخر في الرد. جرّب تاني بعد لحظة.',
  dns: 'مش عارف يوصل لاسم الموقع. جرّب واي فاي بدل البيانات أو العكس.',
  tls: 'الاتصال المشفر فشل. جرّب شبكة تانية، ولو كررت نفس المشكلة ابعتلنا التفاصيل.',
  blocked: 'الموقع رفض الطلب دلوقتي (حماية من الطلبات الكتير). استنى دقيقة وجرّب تاني.',
  http: 'الموقع رد بخطأ. جرّب تاني بعد شوية.',
  parse: 'الموقع رد بشكل غير متوقع. جرّب تاني بعد شوية.',
  busy: 'الموقع مشغول دلوقتي. جرّب تاني بعد شوية.'
};
function onlineMsg(status){
  return ONLINE_MSG[status] || 'مش عارف أجيب نتايج دلوقتي. جرّب تاني بعد شوية.';
}
function detailLine(detail){
  return detail ? '<div class="online-detail">تفاصيل: ' + escHtml(detail) + '</div>' : '';
}
function pad2(n){ return n < 10 ? '0' + n : '' + n; }
function durText(sec){
  var s = Number(sec) || 0;
  if(!s) return '';
  var h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), x = s % 60;
  return h ? (h + ':' + pad2(m) + ':' + pad2(x)) : (m + ':' + pad2(x));
}
function viewsText(v){
  var n = Number(v) || 0;
  if(!n) return '';
  if(n >= 1000000) return (n / 1000000).toFixed(1) + ' مليون مشاهدة';
  if(n >= 1000) return Math.round(n / 1000) + ' ألف مشاهدة';
  return n + ' مشاهدة';
}

/* الفيديوهات: المصدر الأساسي */
function recipeSearch(q){
  q = (q || '').trim();
  if(q.length < 2) return;
  var now = Date.now();
  var hit = recipeCache[q];
  state.recipes.q = q;
  if(hit && now - hit.at < 5 * 60 * 1000){
    state.recipes.loading = false;
    state.recipes.status = hit.status;
    state.recipes.items = hit.items;
    state.recipes.src = hit.src;
    state.recipes.detail = hit.detail;
    state.recipes.reqId = String(++recipeSeq);
    renderOnline();
    return;
  }
  state.recipes.loading = true;
  state.recipes.status = '';
  state.recipes.items = [];
  state.recipes.src = '';
  state.recipes.detail = '';
  var id = String(++recipeSeq);
  state.recipes.reqId = id;
  renderOnline();
  if(typeof MatbakhyOnline === 'undefined' || !MatbakhyOnline || !MatbakhyOnline.recipes){
    state.recipes.loading = false;
    state.recipes.status = 'offline';
    renderOnline();
    return;
  }
  try{
    MatbakhyOnline.recipes(q, id);
  }catch(e){
    state.recipes.loading = false;
    state.recipes.status = 'offline';
    renderOnline();
  }
}

window.__mbRecipes = function(id, json){
  if(String(id) !== String(state.recipes.reqId)) return;
  var d = null;
  try{ d = JSON.parse(json); }catch(e){}
  if(!d){ state.recipes.loading = false; state.recipes.status = 'parse'; renderOnline(); return; }
  state.recipes.loading = false;
  state.recipes.status = d.status;
  state.recipes.items = d.results || [];
  state.recipes.src = d.source || '';
  state.recipes.detail = d.detail || '';
  if(d.status === 'ok' && state.recipes.items.length){
    recipeCache[state.recipes.q] = { at: Date.now(), status: d.status, items: state.recipes.items, src: state.recipes.src, detail: '' };
  }
  renderOnline();
};

/* المقالات: تاب تاني، مش الإجابة الأساسية */
function wikiSearch(q){
  q = (q || '').trim();
  if(q.length < 2) return;
  var now = Date.now();
  var hit = onlineCache[q];
  state.online.q = q;
  if(hit && now - hit.at < 5 * 60 * 1000){
    state.online.loading = false;
    state.online.status = hit.status;
    state.online.items = hit.items;
    state.online.src = hit.src;
    state.online.detail = '';
    state.online.reqId = String(++onlineSeq);
    renderOnline();
    return;
  }
  state.online.loading = true;
  state.online.status = '';
  state.online.items = [];
  state.online.src = '';
  state.online.detail = '';
  var id = String(++onlineSeq);
  state.online.reqId = id;
  renderOnline();
  if(typeof MatbakhyOnline === 'undefined' || !MatbakhyOnline || !MatbakhyOnline.search){
    state.online.loading = false;
    state.online.status = 'offline';
    renderOnline();
    return;
  }
  try{
    MatbakhyOnline.search(q, id);
  }catch(e){
    state.online.loading = false;
    state.online.status = 'offline';
    renderOnline();
  }
}

window.__mbOnline = function(id, json){
  if(String(id) !== String(state.online.reqId)) return;
  var d = null;
  try{ d = JSON.parse(json); }catch(e){}
  if(!d){ state.online.loading = false; state.online.status = 'parse'; renderOnline(); return; }
  state.online.loading = false;
  state.online.status = d.status;
  state.online.items = d.results || [];
  state.online.src = d.source || '';
  state.online.detail = d.detail || '';
  if(d.status === 'ok' && state.online.items.length){
    onlineCache[state.online.q] = { at: Date.now(), status: d.status, items: state.online.items, src: state.online.src };
  }
  renderOnline();
};

/* البحث كله: الفيديوهات أول، والمقالات لما يتطلبها */
function onlineSearch(q){
  q = (q || '').trim();
  if(q.length < 2) return;
  state.otab = 'recipes';
  recipeSearch(q);
  if(state.online.q && state.online.q !== q) { state.online.items = []; state.online.status = ''; state.online.q = ''; }
  renderOnline();
}

function setOnlineTab(t){
  var q = (state.dishQ || '').trim();
  if(t === 'recipes'){
    /* تاب الوصفات بيفتح يوتيوب على طول — مفيش حالة فشل في الطريق الأساسي */
    state.otab = 'recipes';
    renderOnline();
    openYouTubeSearch(q);
    return;
  }
  state.otab = 'info';
  if(q.length >= 2 && state.online.q !== q && !state.online.loading){
    wikiSearch(q);
    return;
  }
  renderOnline();
}

/* الطريق الأساسي: يوتيوب على طول، من غير ما نستنى أي سيرفر */
function ytQuery(dish){
  var t = (dish || '').trim();
  return t.length < 2 ? '' : ('طريقة عمل ' + t + ' المصري');
}
function ytButton(q){
  var t = (q || '').trim();
  if(t.length < 2) return '';
  return '<button class="yt-btn" onclick="openYouTubeSearch(state.dishQ)">▶ دوّر على «' + escHtml(t) + '» في يوتيوب</button>';
}
function openYouTubeSearch(dish){
  var q = ytQuery(dish);
  if(!q) return;
  openYouTube(q);
}
function openYouTube(q){
  q = (q || '').trim();
  if(q.length < 2) return;
  if(typeof MatbakhyOnline !== 'undefined' && MatbakhyOnline && MatbakhyOnline.youtubeSearch){
    try{ MatbakhyOnline.youtubeSearch(q); return; }catch(e){}
  }
  try{ window.open('https://www.youtube.com/results?search_query=' + encodeURIComponent(q), '_blank'); }catch(e){}
}

function openVideo(id){
  if(!id) return;
  if(typeof MatbakhyOnline !== 'undefined' && MatbakhyOnline && MatbakhyOnline.openVideo){
    try{ MatbakhyOnline.openVideo(id); return; }catch(e){}
  }
  try{ window.open('https://www.youtube.com/watch?v=' + encodeURIComponent(id), '_blank'); }catch(e){}
}

function recipeBody(q){
  var r = state.recipes;
  var head = ytButton(q);
  var more = '<div class="yt-more"><a href="javascript:void(0)" onclick="recipeSearch(state.dishQ)">جرّب تجيب النتايج هنا</a></div>';
  if(r.loading) return head + '<div class="online-loading"><span class="spinner"></span> بندوّر…</div>';
  if(r.status === 'ok' && r.items.length){
    var h = head + '<div class="online-head">نتايج من جوه التطبيق</div>';
    for(var i = 0; i < r.items.length; i++){
      var it = r.items[i];
      var d = durText(it.dur);
      var vw = viewsText(it.v);
      h += '<div class="vid-card" onclick="openVideo(\'' + escHtml(it.id) + '\')">' +
             '<div class="vid-thumb"><img src="' + escHtml(it.th) + '" alt="" loading="lazy" onerror="this.onerror=null;this.src=this.src.replace(\'mqdefault\',\'default\')">' +
               (d ? '<span class="vid-dur">' + d + '</span>' : '') + '</div>' +
             '<div class="vid-meta">' +
               '<div class="vid-title">' + escHtml(it.t) + '</div>' +
               '<div class="vid-ch">' + escHtml(it.ch || '') + '</div>' +
               '<div class="vid-sub">' + (it.sub ? escHtml(it.sub) : [vw, it.w ? escHtml(it.w) : ''].filter(function(x){ return x; }).join(' • ')) + '</div>' +
             '</div>' +
           '</div>';
    }
    h += '<div class="online-license">الفيديوهات من يوتيوب — بالضغط عليها بتفتح في تطبيق يوتيوب.</div>';
    return h;
  }
  if(r.q !== q) return head + more;
  if(r.status === 'empty') return head + '<div class="online-quiet">مفيش نتايج هنا للكلمة دي.</div>' + more;
  return head + '<div class="online-quiet">مش عارف أجيب نتايج هنا دلوقتي.</div>' + detailLine(r.detail) + more;
}

function wikiBody(q){
  var o = state.online;
  if(o.q !== q) return '<div class="online-msg">اضغط على التاب ده تاني لو عايز معلومات عن المكوّن.</div>';
  if(o.loading) return '<div class="online-loading"><span class="spinner"></span> بندوّر في المقالات…</div>';
  if(o.status === 'ok' && o.items.length){
    var h = '';
    for(var i = 0; i < o.items.length; i++){
      var it = o.items[i];
      var srcLine = it.u
        ? '<a href="' + escHtml(it.u) + '">' + escHtml(it.src || 'المصدر') + '</a>'
        : escHtml(it.src || '');
      h += '<div class="online-card" onclick="openOnlineItem(' + i + ')">' +
             '<div class="online-title">' + escHtml(it.t) + '</div>' +
             (it.s ? '<div class="online-snip">' + escHtml(it.s) + '</div>' : '') +
             '<div class="online-src">' + srcLine + '</div>' +
           '</div>';
    }
    h += '<div class="online-license">المحتوى من ويكيبيديا تحت رخصة ' +
         '<a href="https://creativecommons.org/licenses/by-sa/4.0/">CC BY-SA 4.0</a> — ' +
         'اضغط على اسم المصدر تفتح المقال الأصلي.</div>';
    return h;
  }
  if(o.status === 'empty') return '<div class="online-msg">مفيش مقال للكلمة دي.</div>';
  return '<div class="online-msg">' + onlineMsg(o.status) + '</div>' + detailLine(o.detail);
}

function renderOnline(){
  var bar = document.getElementById('onlineBar');
  var box = document.getElementById('onlineBox');
  if(!bar || !box) return;
  var q = (state.dishQ || '').trim();
  bar.innerHTML = '';
  box.innerHTML = '';
  if(!ONLINE_ENABLED || q.length < 2) return;

  /* الزر الأساسي جوه التاب، فمفيش زرار تاني فوق يكرره */

  var tab = state.otab === 'info' ? 'info' : 'recipes';
  var tabs = '<div class="online-tabs">' +
      '<button class="otab' + (tab === 'recipes' ? ' on' : '') + '" onclick="setOnlineTab(\'recipes\')">وصفات فيديو</button>' +
      '<button class="otab' + (tab === 'info' ? ' on' : '') + '" onclick="setOnlineTab(\'info\')">معلومات عن المكوّن</button>' +
    '</div>';
  box.innerHTML = tabs + '<div class="online-body">' + (tab === 'recipes' ? recipeBody(q) : wikiBody(q)) + '</div>';
}
function searchIngredientOnline(){
  var q = (state.q || '').trim();
  if(q.length < 2) return;
  go('recipes');
  state.dishQ = q;
  state.recLimit = REC_PAGE;
  var inp = document.getElementById('dishSearch');
  if(inp) inp.value = q;
  renderRecipes();
  onlineSearch(q);
}

function searchDishOnline(){
  if(!state.dish) return;
  var name = state.dish.n;
  go('recipes');
  state.dishQ = name;
  state.recLimit = REC_PAGE;
  var inp = document.getElementById('dishSearch');
  if(inp) inp.value = name;
  renderRecipes();
  openYouTubeSearch(name);
}

function sheetFoot(item){
  return '<div class="sheet-src">' +
    (item && item.u ? '<a href="' + escHtml(item.u) + '">اقرأ المقال كامل على ويكيبيديا</a>' : '') +
    ' — النص ده من ويكيبيديا تحت رخصة ' +
    '<a href="https://creativecommons.org/licenses/by-sa/4.0/">CC BY-SA 4.0</a>' +
    '</div>';
}

function openOnlineItem(i){
  var it = state.online.items[i];
  if(!it) return;
  state.sheetIdx = i;
  state.sheetId = String(++state.sheetSeq);
  document.getElementById('sheetTitle').textContent = it.t;
  document.getElementById('sheetBody').innerHTML =
    '<div class="online-loading"><span class="spinner"></span> بنجيب التفاصيل…</div>';
  document.getElementById('onlineSheet').classList.add('on');
  if(typeof MatbakhyOnline === 'undefined' || !MatbakhyOnline || !MatbakhyOnline.summary){
    document.getElementById('sheetBody').innerHTML =
      '<div class="sheet-text">' + escHtml(it.s || 'مش عارف أجيب التفاصيل دلوقتي.') + '</div>' + sheetFoot(it);
    return;
  }
  try{
    MatbakhyOnline.summary(it.t, state.sheetId);
  }catch(e){
    document.getElementById('sheetBody').innerHTML =
      '<div class="sheet-text">' + escHtml(it.s || 'مش عارف أجيب التفاصيل دلوقتي.') + '</div>' + sheetFoot(it);
  }
}

window.__mbSummary = function(id, json){
  if(String(id) !== String(state.sheetId)) return;
  var d = null;
  try{ d = JSON.parse(json); }catch(e){}
  var body = document.getElementById('sheetBody');
  if(!body) return;
  var item = state.online.items[state.sheetIdx] || {};
  var foot = sheetFoot(item);
  if(d && d.status === 'ok' && d.text){
    body.innerHTML = '<div class="sheet-text">' + escHtml(d.text) + '</div>' + foot;
  }else{
    var why = (d && d.why) ? d.why : '';
    body.innerHTML = '<div class="sheet-text">' + escHtml(item.s || 'مش عارف أجيب التفاصيل دلوقتي. جرّب تاني.') + '</div>' +
      (why ? '<div class="online-detail">تفاصيل: ' + escHtml(why) + '</div>' : '') + foot;
  }
};

function closeOnlineSheet(){
  document.getElementById('onlineSheet').classList.remove('on');
  state.sheetId = '0';
}

window.addEventListener('load', function(){
  var sh = document.getElementById('onlineSheet');
  if(sh) sh.addEventListener('click', function(e){ if(e.target === sh) closeOnlineSheet(); });
});
