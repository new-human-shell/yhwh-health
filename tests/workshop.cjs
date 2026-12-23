// Run with CHROME_PATH=<path> node tests/workshop.cjs and playwright-core.
'use strict';
const {chromium}=require('playwright-core'),path=require('node:path'),fs=require('node:fs'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'../src/main/assets/agent');
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROME_PATH});
  try{
    const p=await browser.newPage({viewport:{width:330,height:770},isMobile:true,hasTouch:true});
    const errors=[];p.on('pageerror',e=>{errors.push(e);console.error(e)});
    p.setDefaultTimeout(4000);
    await p.route('**/*',route=>{
      const url=new URL(route.request().url()),file=path.resolve(root,'.'+url.pathname);
      if(url.host!=='agent.appassets.androidplatform.net'||!file.startsWith(root+'/')||!fs.existsSync(file)){
        errors.push('Unknown request');return route.abort();
      }
      return route.fulfill({path:file});
    });
    await p.addInitScript(()=>{
      window.SettingsHost={name:()=>'YHWH Health',read:()=>localStorage.style||'{}',
        apply:x=>{localStorage.style=x;return true},connected:b=>window.statusFlag=b,
        metrics:()=>JSON.stringify({steps:7841,goal:9876,met7:2,steps7:15346,days7:2,sleepMinutes:745}),
        toolsOnly:()=>false,navigate:to=>window.destination=to,close:()=>{}};
      window.calls=[];
      window.Plan={command(type,body){
        calls.push({type,...JSON.parse(body)});
        const limited=window.limit&&type==='extend';
        setTimeout(()=>dispatchEvent(new CustomEvent('plan-result',{detail:{
          type,accounts:[{signedIn:true,connected:true}],selected:0,textModels:[{slug:'account'}],
          message:limited?'Check limits':undefined,reason:limited?'HTTP 429 · subscription_sharing_usage_limit_exceeded':'',
          result:JSON.stringify(window.reply)
        }})),20);
      }};
    });
    await p.goto('https://agent.appassets.androidplatform.net/index.html');
    const example=t=>p.locator('#ws-examples button').filter({hasText:t}).click();
    const click=s=>p.click(s);
    await example('Walk at a glance');
    assert.match(await p.textContent('#ws-preview'),/2035/);
    await click('#ws-install');
    await p.getByText('Open today’s chart').click();
    assert.equal(await p.evaluate(()=>window.destination),'history');
    await click('#agent-connect');await example('Moonlit walks');await click('#ws-install');
    assert.equal(await p.evaluate(()=>JSON.parse(localStorage.style).historyFirst),true);
    await click('#agent-connect');await click('#ws-undo');assert.equal(await p.evaluate(()=>localStorage.style),'{}');
    await click('#ws-undo');await example('My daily reset');await click('#ws-install');
    await p.fill('.ws-note textarea','private fixture');
    await click('#agent-connect');await example('Scorekeeper');await click('#ws-install');
    const score=p.locator('.program-view');
    await score.locator('input[type=checkbox]').check();
    const team=score.locator('input[type=text]').first();
    await team.fill('');await team.pressSequentially('Wolves');
    assert.equal(await team.evaluate(el=>document.activeElement===el),true);
    assert.equal(await score.getByText('+1 Wolves').count(),1);
    await p.getByText('+1 Wolves').click();await p.reload();await p.waitForSelector('#ws-send');
    await click('#ws-done');assert.match(await p.textContent('.program-view'),/Wolves leads/);
    await p.getByText('Undo round').click();assert.match(await p.textContent('.program-view'),/Tie/);
    assert.equal(await p.inputValue('.ws-note textarea'),'private fixture');
    await click('#agent-connect');
    await p.evaluate(()=>{window.limit=true;window.reply={title:'Night',place:'home',options:{ui:[{target:'agent',title:'My agent',when:'connected'}]}}});
    await p.fill('#ws-ask','Rename the connected agent button');await click('#ws-send');await p.waitForSelector('#ws-retry');
    const payload=await p.evaluate(()=>calls.find(c=>c.type==='extend'));
    assert(payload.instructions.length<32000);
    assert(!/7841|9876|15346|private fixture|745/.test(JSON.stringify(payload)));
    await click('#ws-credits .ws-primary');
    await p.waitForFunction(()=>document.querySelector('#ws-status').textContent.includes('retry when ready'));
    assert.equal(await p.evaluate(()=>calls.filter(c=>c.type==='extend').length),1);
    await p.evaluate(()=>window.limit=false);await click('#ws-retry');await click('#ws-install');
    assert.equal(await p.evaluate(()=>JSON.parse(localStorage.style).ui.at(-1).title),'My agent');
    await click('#agent-connect');await click('#ws-source summary');
    for(const ui of [[{target:'agent',action:'write'}],[{target:'message',title:'Override'}],[{target:'agent',background:'url(https://invalid.test)'}]]){
      await p.fill('#ws-json',JSON.stringify({title:'Invalid',place:'home',options:{ui}}));
      await click('#ws-check');assert.equal(await p.isVisible('#ws-install'),false);
    }
    assert.equal(await p.evaluate(()=>document.body.scrollWidth<=innerWidth),true);
    assert.deepEqual(errors,[]);
    console.log('PASS dashboard, navigation, control installation, readback, undo, restart, mini-program, invalid changes, privacy and explicit credit recovery.');
  }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
