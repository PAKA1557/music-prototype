// Plays the drawn Recap cards in Chromium with the figures RecapDrawnTest wrote, the way the app's web view does.
// Usage: node tests/recap/play.js <folder with *.js> <out folder> [name filter] [width] [height]
const {chromium}=require('playwright'),fs=require('fs'),path=require('path');
const [,,from,out,only='',w='360',h='780']=process.argv,A=path.join(__dirname,'../../app/src/main/');
const TYPE={html:'text/html',js:'text/javascript',png:'image/png',jpg:'image/jpeg',webp:'image/webp',woff2:'font/woff2',ttf:'font/ttf'};
(async()=>{const b=await chromium.launch();fs.mkdirSync(out,{recursive:true});let bad=0;
 await Promise.all(fs.readdirSync(from).filter(f=>f.endsWith('.js')&&f.includes(only)).map(async f=>{const errs=[],cut=[],name=f.slice(0,-3),p=await b.newPage({viewport:{width:+w,height:+h}});
  p.on('pageerror',e=>errs.push(e.message));p.on('console',m=>m.type()==='error'&&errs.push(m.text()));
  await p.route('**/*',r=>{const n=new URL(r.request().url()).pathname.slice(1),file=n==='data.js'?path.join(from,f):n.startsWith('font/recap_')?A+'res/'+n:A+'assets/recap/'+n;if(!fs.existsSync(file)){errs.push('missing '+n);return r.fulfill({status:404,body:''})}r.fulfill({body:fs.readFileSync(file),contentType:TYPE[n.split('.').pop()]||''})});
  await p.addInitScript(()=>{window.LOG=[];window.App={};for(const k of['loaded','ready','at','done','failed'])App[k]=(...a)=>LOG.push([k,...a])});
  await p.goto('https://recap.invalid/index.html');await p.waitForFunction('window.LIVE',null,{timeout:15000}).catch(()=>{throw Error(name+': '+errs.join('\n'))});
  const n=await p.evaluate('PLAY.length'),shots=[];
  for(let i=0;i<n;i++){await p.evaluate(i=>{for(const e of document.querySelectorAll('.card'))e.classList.remove('on');seek(i,.93)},i);await p.waitForTimeout(60);
   // words that are still the design's own, or missing
   const t=await p.evaluate(()=>[...cur.el.querySelectorAll('text')].map(e=>e.textContent).filter(s=>/undefined|NaN|null|\[object/.test(s)));cut.push(...await p.evaluate(()=>[...cur.el.querySelectorAll('text')].map(e=>e.textContent).filter(s=>s.endsWith('…')&&s!=='…').map(s=>cur.card.k+(cur.card.look||0)+' '+s)));if(t.length)errs.push(PLAYname(await p.evaluate(i=>PLAY[i],i))+': '+t.join(' | '));
   shots.push((await p.screenshot({type:'jpeg',quality:80})).toString('base64'))}
  // and once for real: go from card to card
  await p.evaluate(async n=>{LOG.length=0;for(let i=0;i<Math.min(n,3);i++){go(i,i+1<n?i+1:-1);await new Promise(r=>setTimeout(r,1300))}},n);
  const log=await p.evaluate('LOG');const ready=log.filter(l=>l[0]==='ready').map(l=>l[1]);if(ready.join()!==[0,1,2].slice(0,n).join())errs.push('ready: '+ready);if(log.some(l=>l[0]==='failed'))errs.push('failed');
  const names=await p.evaluate('PLAY.map(c=>c.k+c.look)');await p.close();
  const s=await b.newPage({viewport:{width:1500,height:800}});const cw=Math.min(180,1440/8);await s.setContent(`<body style="margin:6px;background:#777;font:11px sans-serif;display:grid;grid-template-columns:repeat(8,${cw}px);gap:5px">${shots.map((x,i)=>`<div><img width="${cw}" src="data:image/jpeg;base64,${x}"><br>${names[i]}</div>`).join('')}`);await s.screenshot({path:path.join(out,name+'.png'),fullPage:true});await s.close();
  bad+=errs.length;console.log(name,n,errs.length?'\n  '+[...new Set(errs)].join('\n  '):'ok',cut.length?'cut short: '+cut.join(' / '):'')}));
 await b.close();process.exit(bad?1:0)})();
const PLAYname=c=>c.k+c.look;
