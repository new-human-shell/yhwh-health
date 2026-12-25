const {chromium}=require('playwright-core');
const http=require('http'),fs=require('fs'),path=require('path'),assert=require('assert/strict');
const server=http.createServer((q,r)=>{const url=new URL(q.url,'http://localhost').pathname;
const base=url.startsWith('/agent/')?'../../src/main/assets': '..';
const p=path.join(__dirname,base,url);if(!fs.existsSync(p)){r.writeHead(404);r.end();return;}
r.setHeader('Content-Type',p.endsWith('js')?'application/javascript':p.endsWith('css')?'text/css':'text/html');fs.createReadStream(p).pipe(r);});
(async()=>{
 await new Promise(ok=>server.listen(0,'127.0.0.1',ok));
 const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||undefined,headless:true,args:['--no-sandbox']});
 try{const p=await browser.newPage(),errors=[];p.on('pageerror',e=>errors.push(e.message));
 await p.goto('http://127.0.0.1:'+server.address().port+'/UI/health.html');
 await p.getByRole('button',{name:'Diet',exact:true}).click();await p.getByRole('button',{name:'Add one to Eat Möse',exact:true}).click();assert.equal(await p.locator('.diet-row span').first().textContent(),'1');
 await p.getByRole('button',{name:'Walk',exact:true}).click();await p.getByRole('button',{name:'View step history'}).click();
 await p.getByLabel('Period',{exact:true}).selectOption('Day');assert.ok(await p.locator('.bar').count()>=23);
 await p.getByRole('button',{name:'Walk',exact:true}).click();await p.getByRole('button',{name:'Connect agent',exact:true}).click();await p.locator('#ws-dialog[open]').waitFor();
 const proposal={place:'home',title:'Purple walk',options:{accent:'#ab45de',ui:[{target:'history',title:'My steps'}]},blocks:[]};
 await p.locator('#ws-source summary').click();await p.locator('#ws-json').fill(JSON.stringify(proposal));await p.locator('#ws-check').click();
 await p.locator('#ws-install').click();await p.locator('#agent-done').click();await p.getByRole('button',{name:'My steps',exact:true}).waitFor();
 await p.reload();await p.getByRole('button',{name:'My steps',exact:true}).waitFor();assert.deepEqual(errors,[]);console.log('Diet increment, history/day, agent edit/install/persistence passed.');
 }finally{await browser.close();server.close();}
})().catch(e=>{console.error(e);process.exitCode=1;});
