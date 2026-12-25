'use strict';
const H=HistoryData, $=id=>document.getElementById(id);
const native=(action,args={})=>{
  const bridge=window.webkit?.messageHandlers.healthHost;
  return bridge?bridge.postMessage({action,...args}):Promise.reject(Error('Open this feature on your iPhone.'));
};
const el=(tag,text='',cls='')=>{const n=document.createElement(tag);n.textContent=text;if(cls)n.className=cls;return n;};
const btn=(label,action,cls='')=>{const n=el('button',label,cls);n.type='button';n.onclick=()=>Promise.resolve().then(action).catch(report);return n;};
const report=e=>{$('notice').textContent=e?.message||String(e);};
const row=(...children)=>{const n=el('div','','row');n.append(...children);return n;};
const section=(...children)=>{const n=el('section');n.append(...children);return n;};
const controlled=(n,target)=>{n.dataset.control=target;return n;};
const localJSON=(k,defaultValue)=>{try{return JSON.parse(localStorage.getItem(k))??defaultValue;}catch{return defaultValue;}};
const defaults={goal:6000,stride:75,unit:'km',kcal:0};
let prefs={...defaults,...localJSON('walk.settings',{})}, diet=localJSON('diet.days',{});
let styles=localJSON('health.styles',{}), connected=false, toolPage=false;
let page=['WALK','DIET','SLEEP'].includes(styles.startTab)?styles.startTab:'WALK';
let dataset=H.empty(), tracking={on:false,cursor:0,segments:[]}, db, ready=false, pulling=false, pendingImport;
let chart={key:H.dateKey(Date.now()),span:'Week',source:'Phone',mode:'Steps',zoom:1};
let lastChart='',renderVersion=0, selectedHour=null, appleSleep=[], sleepAccess=localJSON('sleep.access',false);
const periods={Day:1,Week:7,Month:30,'13 weeks':91,Year:365};
const labels={WALK:'Walk',DIET:'Diet',SLEEP:'Big Dark Terror'};
const seed=['Eat Möse','Fick die Möse','Dreier Möse','Analen Möse','Deep sowing','Solo sowing'];
let writeQueue=Promise.resolve();
function save() {
  const data=structuredClone({dataset,tracking});
  writeQueue=writeQueue.catch(()=>{}).then(()=>new Promise((resolve,reject)=>{
    const tx=db.transaction('history','readwrite');tx.objectStore('history').put(data,'state');
    tx.oncomplete=resolve;tx.onerror=()=>reject(tx.error);tx.onabort=()=>reject(tx.error||Error('History save was interrupted.'));
  }));
  return writeQueue;
}
async function boot() {
  db=await new Promise((resolve,reject)=>{const open=indexedDB.open('yhwh-health',1);
    open.onupgradeneeded=()=>open.result.createObjectStore('history');
    open.onsuccess=()=>resolve(open.result);open.onerror=()=>reject(open.error);
  });
  const data=await new Promise((resolve,reject)=>{const get=db.transaction('history').objectStore('history').get('state');get.onsuccess=()=>resolve(get.result);get.onerror=()=>reject(get.error);});
  if(data){dataset=data.dataset;tracking=data.tracking;}
  ready=true;render();syncWidget();
  if(prefs.walkAlerts&&tracking.on)await native('walkAlerts',{enabled:true,request:false});
  await refreshMotion();
  if(sleepAccess)await refreshSleep();
}
function syncWidget(){
  if(!ready||!window.webkit?.messageHandlers?.healthHost)return;
  const key=H.dateKey(Date.now());native('snapshot',{steps:findDay(key).total,goal:prefs.goal,day:key}).catch(report);
}
function findDay(key){return dataset.steps.find(d=>d.date===key)??{date:key,total:0,minutes:[]};}
function localMetrics(){
  const today=H.dateKey(Date.now()), recent=dataset.steps.filter(d=>d.date>=H.shifted(today,-6)&&d.date<=today);
  const s=dataset.sleep.filter(s=>!s.incomplete).sort((a,b)=>Date.parse(b.end)-Date.parse(a.end))[0];
  return {steps:findDay(today).total,goal:prefs.goal,steps7:recent.reduce((n,d)=>n+d.total,0),days7:recent.length,
    met7:recent.filter(d=>d.total>=prefs.goal).length,distanceKm:findDay(today).total*prefs.stride/100000,
    sleepMinutes:s?Math.round((Date.parse(s.end)-Date.parse(s.start))/60000):0};
}
async function refreshMotion() {
  if(!ready||pulling||(!tracking.on&&!tracking.segments.length))return;
  pulling=true;
  try{
    const now=Date.now();
    if(tracking.on && tracking.cursor<now){tracking.segments.push([tracking.cursor,now]);tracking.cursor=now;}
    // Resolve contiguous pending spans together so short reloads cannot round a single step twice.
    const spans=[];
    for(const [a,b] of tracking.segments) {
      if(spans.length&&spans.at(-1)[1]===a)spans.at(-1)[1]=b;else spans.push([a,b]);
    }
    tracking.segments=spans;
    while(tracking.segments.length) {
      const span=tracking.segments[0], start=Math.max(span[0],now-7*H.day+1000), stop=span[1];
      if(stop<=start){tracking.segments.shift();continue;}
      const hour=new Date(start);hour.setMinutes(0,0,0);
      // Fixed elapsed hours preserve both 1am hours during a fall clock change.
      let boundary=+hour+3600000;while(boundary<=start)boundary+=3600000;
      const end=Math.min(boundary,stop);
      const count=await native('phone',{start,end});
      if(!Number.isSafeInteger(count)||count<0)throw Error('The step counter returned an invalid total.');
      const key=H.dateKey(start), day=findDay(key);
      if(count){
        const slot=Math.floor((end-1)/60000), minute=day.minutes.find(m=>m[0]===slot);
        if(minute){minute[1]+=count;minute[2]+=count;}else day.minutes.push([slot,count,count]);
        day.total+=count;if(!dataset.steps.includes(day))dataset.steps.push(day);
      }
      span[0]=end;if(end===stop)tracking.segments.shift();
      if(!tracking.segments.length||boundary===end)await save();
    }
    await save();syncWidget();if(page==='WALK'||page==='history')render();
  } finally {pulling=false;}
}
async function toggleTracking(){
  if(!ready||pulling)return;
  const now=Date.now();
  if(tracking.on){tracking.segments.push([tracking.cursor,now]);tracking.on=false;}
  else {
    await native('phone',{start:now-1000,end:now});
    tracking.on=true;tracking.cursor=Date.now();
  }
  await save();render();if(prefs.walkAlerts)await native('walkAlerts',{enabled:tracking.on,request:false});await refreshMotion();
}
async function refreshSleep(){
  const now=Date.now();appleSleep=await native('healthSleep',{start:now-30*H.day,end:now});
  if(page==='SLEEP'||page==='history')render();
}
function navigate(next){toolPage=false;$('agent-home').hidden=true;$('dashboard').hidden=false;page=next;selectedHour=null;render();window.scrollTo(0,0);}
function openTools(open=true){toolPage=true;$('dashboard').hidden=true;$('agent-home').hidden=false;Workshop.refresh();if(open)Workshop.open();window.scrollTo(0,0);}
function applyControlStyles() {
  for(const n of document.querySelectorAll('[data-control]')){
    if(n.dataset.base===undefined)n.dataset.base=n.textContent;
    const target=n.dataset.control, merged={};
    for(const r of styles.ui||[])if(r.target===target&&(!r.when||r.when==='always'||r.when===(connected?'connected':'disconnected')))Object.assign(merged,r);
    n.textContent=merged.title||n.dataset.base;
    n.style.backgroundColor=merged.background||'';n.style.color=merged.color||'';n.style.borderRadius=merged.radius==null?'':merged.radius+'px';
    n.style.fontFamily=merged.font||'';n.style.fontSize=merged.size==null?'':merged.size+'px';
    if(merged.subtitle){const sub=el('small',merged.subtitle);sub.style.display='block';sub.style.color=merged.subtitleColor||'';sub.style.fontSize=(merged.subtitleSize||11)+'px';n.append(sub);}
  }
}
function render(){
  renderVersion++;
  document.documentElement.style.setProperty('--bg',styles.background||'#100d15');
  document.documentElement.style.setProperty('--accent',styles.accent||'#dfc7f8');
  const b=$('body');b.replaceChildren();$('notice').textContent='';
  const tabs=$('tabs');tabs.replaceChildren();
  for(const t of (styles.tabs||'WDS')){const name={W:'WALK',D:'DIET',S:'SLEEP'}[t];if(!name)continue;const node=controlled(btn(labels[name],()=>navigate(name)),name.toLowerCase());node.setAttribute('aria-pressed',page===name);tabs.append(node);}
  if(page==='WALK')drawWalk(b);else if(page==='DIET')drawDiet(b);else if(page==='settings')drawSettings(b);else if(page==='SLEEP')drawSleep(b);else drawChart(b,renderVersion).catch(report);
  applyControlStyles();
}
function openChart(mode,span='Week',key=H.dateKey(Date.now())){chart={...chart,mode,span,key,zoom:1};navigate('history');}
function drawWalk(b){
  const tools=row(controlled(btn(connected?'Talk to agent':'Connect agent',()=>openTools(true),'primary'),'agent'),controlled(btn('My tools',()=>openTools(false)),'tools'));
  const d=findDay(H.dateKey(Date.now())), ratio=Math.min(1,d.total/prefs.goal);
  const counter=btn(d.total.toLocaleString(),()=>openChart('Steps','Day'),'count plain-button');counter.style.color=styles.stepsColor||'';if(styles.stepsSize)counter.style.fontSize=styles.stepsSize+'px';
  const bar=el('div','','progress'),fill=el('span');fill.style.width=Math.round(100*ratio)+'%';bar.append(fill);
  const card=section(el('h2',tracking.on?'Steps today':'Steps today · Paused'),counter,bar,btn('Goal '+prefs.goal.toLocaleString()+' · '+Math.round(ratio*100)+'% · Edit',()=>navigate('settings'),'plain-button'));
  card.className='hero'+(styles.showPhoto===false?' plain':'');
  if(styles.showDistance!==false){let km=d.total*prefs.stride/100000;card.append(el('p','Estimated '+(prefs.unit==='mi'?km/1.609344:km).toFixed(2)+' '+prefs.unit+(prefs.kcal?' · '+Math.round(d.total*prefs.kcal/1000)+' kcal':'')));}
  const week=section(el('h3','Last seven days'));const buckets=[];
  for(let i=-6;i<=0;i++){const key=H.shifted(H.dateKey(Date.now()),i);buckets.push({label:new Date(H.dayStart(key)).toLocaleDateString(undefined,{weekday:'short'}),count:findDay(key).total,action:()=>openChart('Steps','Day',key)});}
  week.append(bars(buckets),row(controlled(btn('View step history',()=>openChart('Steps')),'history'),btn('Overlay',()=>openChart('Overlay','Day'))));
  b.append(tools,...(styles.historyFirst?[week,card]:[card,week]),row(btn(tracking.on?'Pause':'Resume tracking',toggleTracking),btn('Import / export',()=>navigate('settings'))));
  if(styles.showQuote!==false)b.append(section(el('h3','YHWH'),el('p','Get up. We gotta start somewhere.')));
}
function drawDiet(b){
  const key=H.dateKey(Date.now()), values=diet[key]||seed.map(()=>0), today=section(el('h2','Seed spread'),el('p','Today'));
  seed.forEach((s,i)=>{const r=el('div','','diet-row');function change(n){values[i]=Math.max(0,Math.min(100000,values[i]+n));diet[key]=values;localStorage.setItem('diet.days',JSON.stringify(diet));render();}
    const dec=btn('−',()=>change(-1)),inc=btn('+',()=>change(1));dec.setAttribute('aria-label','Subtract one from '+s);inc.setAttribute('aria-label','Add one to '+s);
    r.append(el('strong',s),dec,el('span',String(values[i])),inc);today.append(r);});
  b.append(today);const list=section(el('h2','Recent entries'));for(const key of Object.keys(diet).sort().reverse().slice(0,31))list.append(el('p',key+' · '+seed.map((s,i)=>diet[key][i]?s+' '+diet[key][i]:'').filter(Boolean).join(' · ')));b.append(list);
}
function drawSleep(b){
  const sessions=[...dataset.sleep,...appleSleep].sort((a,b)=> +new Date(b.end)-new Date(a.end));
  const s=sessions[0];b.append(section(el('h2','Latest sleep estimate'),el('p',s?new Date(s.start).toLocaleString()+' – '+new Date(s.end).toLocaleString():'No estimate yet'),
    row(btn('Sleep chart',()=>openChart('Sleep')),btn('Overlay steps',()=>openChart('Overlay','Day'))),
    btn(sleepAccess?'Refresh Apple Health sleep':'Read sleep from Apple Health',async()=>{await native('healthAuthorize');sleepAccess=true;localStorage.setItem('sleep.access','true');await refreshSleep();})));
  if(sleepAccess)b.append(btn('Hide Apple Health sleep',()=>{sleepAccess=false;appleSleep=[];localStorage.setItem('sleep.access','false');render();}));
  const history=section(el('h3','Sleep history'));for(const s of sessions.slice(0,100))history.append(el('p',new Date(s.start).toLocaleString()+' – '+new Date(s.end).toLocaleTimeString()+(s.incomplete?' · incomplete':'')));b.append(history);
}
function drawSettings(b){
  const settings=section(el('h2','Step settings'));
  for(const [k,label,min,max] of [['goal','Daily goal',1,100000],['stride','Step length (cm)',10,250],['kcal','Estimated kcal per 1,000 steps',0,500]]) {
    const l=el('label',label),i=el('input');i.type='number';i.min=min;i.max=max;i.value=prefs[k];
    i.onchange=()=>{const x=i.valueAsNumber;if(!Number.isInteger(x)||x<min||x>max){i.value=prefs[k];return;}prefs[k]=x;localStorage.setItem('walk.settings',JSON.stringify(prefs));syncWidget();};l.append(i);settings.append(row(l));
  }
  settings.append(row(el('span','Distance'),...['km','mi'].map(u=>btn(u,()=>{prefs.unit=u;localStorage.setItem('walk.settings',JSON.stringify(prefs));render();},prefs.unit===u?'primary':''))));
  settings.append(btn(prefs.walkAlerts?'Turn off walking alerts':'Enable walking alerts',async()=>{
    const enabled=!prefs.walkAlerts;
    await native('walkAlerts',{enabled,request:enabled});
    if(enabled&&!tracking.on)await native('walkAlerts',{enabled:false,request:false});
    prefs.walkAlerts=enabled;localStorage.setItem('walk.settings',JSON.stringify(prefs));render();
  }),el('p','Start and finish alerts use live steps while the app is active.','subtle'));
  b.append(settings,section(el('h2','Import / export'),el('p','Back up local steps and imported sleep sessions. Apple Health readings stay in Apple Health.'),
    row(btn('Import history',async()=>{if(!ready)throw Error('History is still loading.');const imported=H.parse(await native('import'));pendingImport=imported;$('backup-summary').textContent=imported.steps.length+' days and '+imported.sleep.length+' sleep intervals. Overlapping minutes keep the larger count.';$('backup-confirm').showModal();}),
      btn('Export history',()=>native('export',{filename:'yhwh-health.json',contents:JSON.stringify(dataset)})))),btn('Back to Walk',()=>navigate('WALK')));
}
function bars(buckets,mode='Steps',zoom=1) {
  const wrap=el('div','','chart-scroll'), container=el('div','','bars');container.style.width=Math.max(100,zoom*100)+'%';
  const high=Math.max(1,...buckets.map(b=>b.count)),smax=Math.max(1,...buckets.map(b=>b.sleep||0));
  for(const x of buckets){const n=btn('',x.action||(()=>{}),'bar');n.setAttribute('aria-label',x.label+': '+x.count+(mode==='Sleep'?' minutes':' steps'));
    if(mode==='Overlay'){const s=el('i','','sleep');s.style.height=Math.max(1,42*(x.sleep||0)/smax)+'%';n.append(s);}
    const bar=el('i','',mode==='Sleep'?'sleep':x.estimated?'estimated':'');bar.style.height=Math.max(1,(mode==='Overlay'?42:80)*x.count/high)+'%';n.append(bar,el('span',x.short??x.label));container.append(n);}
  wrap.append(container);return wrap;
}
function selectField(label,values,current,action){
  const node=el('select');node.setAttribute('aria-label',label);
  for(const value of values){const opt=el('option',value);opt.value=value;node.append(opt);}
  node.value=current;node.onchange=()=>Promise.resolve(action(node.value)).catch(e=>{node.value=current;report(e);});return node;
}
async function drawChart(b,version){
  const {key,span,mode,source,zoom}=chart, days=periods[span], startKey=H.shifted(key,1-days);
  const from=H.dayStart(startKey),end=H.dayStart(H.shifted(key,1));
  const picker=el('input');picker.type='date';picker.value=key;picker.setAttribute('aria-label','Period ending');
  picker.onchange=()=>{if(picker.value){chart.key=picker.value;selectedHour=null;render();}};
  const move=n=>{chart.key=H.shifted(key,n*days);selectedHour=null;render();};
  b.append(row(selectField('Chart',['Steps','Sleep','Overlay'],mode,m=>{chart.mode=m;selectedHour=null;render();}),
    selectField('Period',Object.keys(periods),span,s=>{chart.span=s;selectedHour=null;render();})),
    row(btn('‹',()=>move(-1)),picker,btn('›',()=>move(1))),
    row(el('span','Source'),selectField('Step source',['Phone','Apple Health'],source,async s=>{if(s==='Apple Health')await native('healthAuthorize');chart.source=s;selectedHour=null;render();})),
    row(btn('−',()=>{chart.zoom=Math.max(1,zoom/1.5);render();}),btn('+',()=>{chart.zoom=Math.min(8,zoom*1.5);render();}),btn('Share',()=>native('share',{text:lastChart}))));
  const body=section(el('h2',mode+' history'),el('p','Loading…'));b.append(body);lastChart='';
  const hourly=span==='Day';
  let readings=[],nights=dataset.sleep;
  if(source==='Apple Health'&&mode!=='Sleep')readings=await native('healthSteps',{start:from,end,hourly});
  if(sleepAccess&&mode!=='Steps')nights=[...nights,...await native('healthSleep',{start:from,end})];
  if(version!==renderVersion)return;
  const slots=[], fmt=new Intl.DateTimeFormat(undefined,{hour:'numeric',timeZoneName:'short'}), shortDay=new Intl.DateTimeFormat(undefined,{month:'short',day:'numeric'});
  const minuteStart=selectedHour!==null&&hourly&&source==='Phone'&&mode!=='Sleep'?selectedHour:null;
  const start=minuteStart??from, until=minuteStart===null?end:start+3600000;
  const keyOf=t=>minuteStart!==null?Math.floor(t/60000):hourly?Math.floor((t-from)/3600000):H.dateKey(t);
  const phoneCounts=new Map(), estimates=new Map();
  if(hourly){for(const m of findDay(key).minutes){const k=keyOf(m[0]*60000);phoneCounts.set(k,(phoneCounts.get(k)||0)+m[1]);estimates.set(k,(estimates.get(k)||0)+m[2]);}}
  else for(const d of dataset.steps)phoneCounts.set(d.date,d.total);
  const hkCounts=new Map(readings.map(r=>[keyOf(r.time),r.count]));
  for(let t=start;t<until;){
    const next=minuteStart!==null?t+60000:hourly?t+3600000:H.dayStart(H.shifted(H.dateKey(t),1));
    const k=keyOf(t),value=(source==='Phone'?phoneCounts:hkCounts).get(k)||0;
    const sleep=Math.round(H.asleep(nights,t,next)/60000);
    const label=minuteStart!==null?new Date(t).toLocaleTimeString(undefined,{hour:'numeric',minute:'2-digit'}):hourly?fmt.format(t):shortDay.format(t);
    const time=t;
    slots.push({label,count:mode==='Sleep'?sleep:value,sleep,estimated:estimates.get(k)>0,
      short:minuteStart!==null?(slots.length%5===0?H.pad(new Date(t).getMinutes()):''):hourly?String(new Date(t).getHours()):days>13?'':String(new Date(t).getDate()),
      action:()=>{if(!hourly)openChart(mode,'Day',H.dateKey(time));else if(minuteStart===null&&source==='Phone'&&mode!=='Sleep'){selectedHour=time;render();}else report(label+' · '+(mode==='Sleep'?sleep+' min':value+' steps'));}});
    t=next;
  }
  let visible=slots;
  if(days>=91){
    const grouped=new Map();
    for(let i=0;i<slots.length;i++){const k=H.shifted(startKey,i).slice(0,7), prev=grouped.get(k)||{label:k,short:k.slice(5),count:0,sleep:0,action:()=>openChart(mode,'Month',H.shifted(k+'-01',27))};prev.count+=slots[i].count;prev.sleep+=slots[i].sleep;grouped.set(k,prev);}
    visible=[...grouped.values()];
  }
  const sum=slots.reduce((n,x)=>n+x.count,0), unit=mode==='Sleep'?'min asleep':'steps';
  lastChart=mode+' · '+startKey+' – '+key+' · '+sum.toLocaleString()+' '+unit;
  const plot=bars(visible,mode,zoom);
  if(visible.length>20)plot.querySelector('.bars').style.minWidth=(visible.length*21)+'px';
  let pinchStart=0;
  const dist=ev=>Math.hypot(ev.touches[0].clientX-ev.touches[1].clientX,ev.touches[0].clientY-ev.touches[1].clientY);
  plot.ontouchstart=ev=>{if(ev.touches.length===2)pinchStart=dist(ev);};
  plot.addEventListener('touchmove',ev=>{if(pinchStart&&ev.touches.length===2){ev.preventDefault();chart.zoom=Math.min(8,Math.max(1,zoom*dist(ev)/pinchStart));plot.querySelector('.bars').style.width=chart.zoom*100+'%';}},{passive:false});
  plot.ontouchend=()=>{pinchStart=0;};
  body.replaceChildren(el('h2',sum.toLocaleString()+' '+unit),el('p',startKey===key?key:startKey+' – '+key),plot);
  if(mode==='Overlay')body.append(el('p','Green · steps    Purple · sleep','subtle'));
  if(hourly&&source==='Phone'&&mode!=='Sleep')body.append(el('p','Amber marks estimated times. Older daily totals can have no minute breakdown.','subtle'));
  if(minuteStart!==null)body.append(btn('All hours',()=>{selectedHour=null;render();}));
  for(const x of visible){const line=btn(x.label+' · '+x.count.toLocaleString()+' '+unit+(mode==='Overlay'?' · '+x.sleep+' min asleep':''),x.action,'history-row');body.append(line);}
}

window.SettingsHost={
  name:()=> 'YHWH Health',read:()=>JSON.stringify(styles),
  apply:raw=>{try{const obj=JSON.parse(raw);if(!obj||Array.isArray(obj)||raw.length>65536)return false;
    localStorage.setItem('health.styles',raw);styles=obj;render();return true;}catch{return false;}},
  connected:value=>{connected=!!value;if(!toolPage)render();},toolsOnly:()=>true,metrics:()=>JSON.stringify(localMetrics()),
  navigate:target=>{if([...Object.keys(labels),'settings','history'].includes(target)){navigate(target);}},
  close:()=>navigate('WALK')
};
if(window.webkit?.messageHandlers?.healthHost){
  window.Plan={command:(op,payload)=>native('plan',{op,payload}).catch(e=>{
    window.dispatchEvent(new CustomEvent('plan-result',{detail:{type:op,message:e.message||String(e)}}));
  })};
  window.NativeCapabilities={
    describe:()=>JSON.stringify({version:1,operations:['page'],schemas:{page:{title:'text',html:'document'}},permissions:[],services:[],providers:[],sensors:[],intents:[]}),
    request:async(token,raw)=>{try{const req=JSON.parse(raw);if(req.op!=='page')throw Error('Unsupported iOS action.');
      const value=await native('page',{title:req.title,html:req.html});
      window.dispatchEvent(new CustomEvent('native-capability',{detail:{token,ok:true,value}}));
    }catch(e){window.dispatchEvent(new CustomEvent('native-capability',{detail:{token,ok:false,error:{message:e.message||String(e)}}}));}}
  };
  window.Snippets={exportFile:contents=>native('export',{filename:'yhwh-health-tools.json',contents}).catch(report),
    importFile:async()=>{try{const json=await native('import');window.dispatchEvent(new CustomEvent('snippet-file',{detail:{json}}));}
      catch(e){window.dispatchEvent(new CustomEvent('snippet-file',{detail:{message:e.message||String(e)}}));}}};
  window.DeviceTools={request:async(token,action,text)=>{
    const done=detail=>window.dispatchEvent(new CustomEvent('tool-result',{detail:{token,...detail}}));
    try{let value;
      if(action==='readText')value={text:await native('import')};
      else if(action==='saveText'){await native('export',{contents:text,filename:'yhwh-tool.txt'});value={saved:true};}
      else if(action==='shareText')value=await native('share',{text});
      else throw Error('This action is unavailable on this iPhone.');
      done({value});
    }catch(e){done({error:e.message||String(e)});}
  }};
}
$('settings').onclick=()=>navigate('settings');
$('agent-done').onclick=()=>navigate('WALK');$('agent-connect').onclick=()=>Workshop.open();
$('cancel-import').onclick=()=>{pendingImport=null;$('backup-confirm').close();};
$('merge-import').onclick=async()=>{try{if(!pendingImport)return;dataset=H.merge(dataset,pendingImport);pendingImport=null;await save();syncWidget();$('backup-confirm').close();navigate('WALK');report('History merged.');}catch(e){report(e);}};
window.addEventListener('health-resume',()=>{refreshMotion().catch(report);if(sleepAccess)refreshSleep().catch(report);});
setInterval(()=>{if(!document.hidden)refreshMotion().catch(report);},60000);
document.addEventListener('DOMContentLoaded',()=>boot().catch(report));
