(() => {
  'use strict';
  const host = window.SettingsHost;
  const example = {title:'Walk at a glance',place:'home',blocks:[
    {type:'meter',label:'Steps today',expr:'steps',max:'goal'},
    {type:'value',label:'Remaining',unit:'steps',expr:['max',0,['-','goal','steps']]},
    {type:'value',label:'Daily average · 7 days',unit:'steps',expr:['round',['/','steps7','days7']],when:'days7'},
    {type:'button',label:'Open today’s chart',action:'open',args:{screen:'history'}}
  ]};
  const targets=['agent','tools','walk','diet','sleep','title','settings','history'];
  const isColor=c=>typeof c==='string'&&/^#[0-9a-f]{6}$/i.test(c);
  const valid=(k,v)=>{
    switch(k){
      case 'target':return targets.includes(v);
      case 'when':return ['always','connected','disconnected'].includes(v);
      case 'title':case 'subtitle':return typeof v==='string'&&!!v.trim()&&v.length<=48&&!/[\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/.test(v);
      case 'background':case 'color':case 'subtitleColor':return isColor(v);
      case 'font':return ['monospace','serif','sans-serif'].includes(v);
      case 'size':return Number.isInteger(v)&&v>=11&&v<=28;
      case 'subtitleSize':return Number.isInteger(v)&&v>=10&&v<=20;
      case 'radius':return Number.isInteger(v)&&v>=0&&v<=32;
      default:return false;
    }
  };
  function checkUI(list){
    return Array.isArray(list)&&list.length>=1&&list.length<=32&&list.every(r=>r&&targets.includes(r.target)&&
      Object.keys(r).some(k=>k!=='target'&&k!=='when')&&Object.entries(r).every(([k,v])=>valid(k,v)));
  }
  function preview(root,key,value){
    if(key!=='ui')return false;
    for(const r of value){
      const title=document.createElement('small'),box=document.createElement('div');
      title.textContent=r.target+' · '+(r.when||'always');
      box.className='health-control';
      Object.assign(box.style,{background:r.background||'#DFC7F8',color:r.color||'#100D15',
        fontFamily:r.font||'sans-serif',fontSize:(r.size||15)+'px',borderRadius:(r.radius??14)+'px'});
      box.textContent=r.title||r.target;
      if(r.subtitle){const sub=document.createElement('div');sub.textContent=r.subtitle;
        sub.style.fontSize=(r.subtitleSize||11)+'px';sub.style.color=r.subtitleColor||'inherit';box.append(sub)}
      root.append(title,box);
    }
    return true;
  }
  const metrics={steps:'Phone steps today',goal:'Current daily step target',steps7:'Total phone steps in last seven days, including today',
    days7:'Days with readings in that window',met7:'Days reaching current target in that window',distanceKm:'Estimated km today',
    sleepMinutes:'Latest completed local sleep session minutes or 0 if unavailable'};
  // Read these values only when rendering the local card. Do not add them to any request.
  let snapshot={},stamp=0;
  function read(){
    if(performance.now()-stamp>1500||!stamp){
      try{snapshot=JSON.parse(host.metrics());stamp=performance.now()}catch{snapshot={}}
    }
    return snapshot;
  }
  function apply(values){
    const raw=JSON.stringify(values);
    if(!host.apply(raw)||host.read()!==raw)return false;
    const status=document.getElementById('health-status');
    status.textContent=Object.keys(values).length?'Display settings saved and checked. Tap Done to view them.':'';
    return true;
  }
  Workshop.setup({
    name:host.name(),places:{home:'My tools'},metrics,read,apply,preview,
    connection:online=>{host.connected(online);document.getElementById('agent-connect').textContent=online?'Talk to agent':'Connect agent'},
    actions:{open:{label:'Show a Health screen',args:{screen:['WALK','DIET','SLEEP','settings','history']},
      run:({screen})=>host.navigate(screen)}},
    options:{background:'color',accent:'color',stepsColor:'color',stepsSize:{min:28,max:76},
      historyFirst:[false,true],showQuote:[true,false],showPhoto:[true,false],showDistance:[true,false],
      tabs:['WDS','WSD','DWS','DSW','SWD','SDW'],startTab:['WALK','DIET','SLEEP'],ui:'controls'},
    check:{controls:checkUI},
    merge:(all,next)=>{const controls=[...(all.ui||[]),...(next.ui||[])];Object.assign(all,next);if(controls.length)all.ui=controls},
    guide:'This is a local health dashboard. Only names and descriptions of variables are provided. Never ask for personal readings or diagnose, advise treatment, change medical records, tracking, system permissions, or the actual step goal. A separate local goal input is OK. Widget data is user-managed. History opens today’s chart. tabs is order of Walk, Diet and Sleep. startTab applies at next cold start. '+
      'For existing controls use options.ui (controls) as an array of 1–32 rules like {"target":"agent","when":"connected","title":"My agent","subtitle":"Ask me","size":18,"subtitleSize":12}. Valid targets '+targets.join(', ')+
      '. Each rule needs target and at least one edit. Optional when always/connected/disconnected. Allowed properties title and subtitle (1–48 characters), size integer 11–28, subtitleSize 10–20, radius 0–32, font serif/monospace/sans-serif, color, subtitleColor and background #RRGGBB. Existing buttons retain behavior.',
    examples:[
      {ask:'Show steps left today and this week’s average, with a shortcut to my chart.',tool:example},
      {ask:'Put history first and use a teal palette. Give the connected agent button two lines.',tool:{
        title:'Moonlit walks',place:'home',options:{accent:'#A3EAD2',stepsColor:'#FFFFFF',background:'#0F1F24',historyFirst:true,
          ui:[{target:'agent',when:'connected',title:'My agent',subtitle:'Talk to ChatGPT',size:17,subtitleSize:11},
            {target:'sleep',title:'Sleep',font:'serif'}]},blocks:[]}},
      {ask:'Give me a local checklist, water counter and notes for a new day.',tool:{
        title:'My daily reset',place:'home',blocks:[
          {type:'stepper',label:'Glasses of water',key:'glasses',start:0},
          {type:'check',label:'Packed a snack',key:'snack',start:0},
          {type:'button',label:'Reset count and checkbox',set:{glasses:0,snack:0}},
          {type:'note',label:'Personal notes',key:'journal'}
        ]}}
    ]
  });
})();
