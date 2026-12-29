// Scenery that belongs to its season. s: 0 winter, 1 spring, 2 summer, 3 fall. Replaces the season-blind drawings of cards.js.
const tf=(x,y,s=1,r=0)=>`transform="translate(${x} ${y}) rotate(${r}) scale(${s})"`;
const LEAF='M0 -9L2.4 -4.6 7.6 -6 5.8 -1.4 9 1.6 3.6 3 1 6.4 .8 11H-.8L-1 6.4 -3.6 3 -9 1.6 -5.8 -1.4 -7.6 -6 -2.4 -4.6Z',PETAL='M0 -6Q5 -4 4 2Q2 6 0 5Q-2 6 -4 2Q-5 -4 0 -6Z';
const LEAVES=['#d9482b','#f08a2c','#f6b93b','#a8321f'];
/** What falls through the air: snow, petals, (summer) drifting lights, leaves. */
function air(s,n,seed=9){const r=rng(seed*31+s);return g('air',Array.from({length:n},(_,i)=>`<g data-k="f${i}">${s===0?C(0,0,1.2+r()*2.4,'#ffffff','opacity=".9"'):s===1?P(PETAL,i%3?'#ffb9c9':'#ff9db4'):s===2?C(0,0,2,'#fff2a0','opacity=".85"'):P(LEAF,LEAVES[i%4])}</g>`).join(''))}
function airMove(q,t,s,n,seed=9){const r=rng(seed*97+s);for(let i=0;i<n;i++){const x=r()*380-10,y=r()*660,v=[34,30,-9,44][s]*(.7+r()*.6),w=r()*6,sz=.7+r()*.7;const yy=((y+t*v)%670+670)%670-15;
  q['f'+i].setAttribute('transform',`translate(${(x+Math.sin(t*(.6+w*.1)+w)*(s===0?9:22)).toFixed(1)} ${yy.toFixed(1)}) rotate(${s===0||s===2?0:((t*(40+w*9)+w*60)%360).toFixed(0)}) scale(${sz.toFixed(2)})`);
  const clear=seed!==8&&seed!==12&&yy>84&&yy<212&&x>44&&x<316?.18:1;q['f'+i].setAttribute('opacity',(clear*(s===2?.35+.65*Math.abs(Math.sin(t*1.3+w)):1)).toFixed(2))}}
const pine=(x,y,k,c,snow)=>`<g ${tf(x,y,k)}>${B(-3,-4,6,14,'#3a2a35')}${[0,1,2].map(i=>P(`M0 ${-92+i*22}L${17+i*7} ${-48+i*24}H${-17-i*7}Z`,c)+(snow?P(`M0 ${-92+i*22}L${9+i*3} ${-69+i*24}Q4 ${-73+i*24} 1 ${-67+i*24}T${-9-i*3} ${-69+i*24}Z`,'#f6f9ff'):'')).join('')}</g>`;
const blossom=(x,y,k)=>`<g ${tf(x,y,k)}>${[0,72,144,216,288].map(a=>`<path d="M0 0Q-9 -8 -5 -15L0 -12 5 -15Q9 -8 0 0Z" fill="#ffd3dd" transform="rotate(${a})"/>`).join('')}${C(0,0,3,'#e2627f')}</g>`;
const rgb=h=>[1,3,5].map(i=>parseInt(h.slice(i,i+2),16)),shade=(h,k)=>'#'+rgb(h).map(v=>Math.round(k<0?v*(1+k):v+(255-v)*k).toString(16).padStart(2,'0')).join('');
const MAPLE=[[0,-9],[2.4,-4.6],[7.6,-6],[5.8,-1.4],[9,1.6],[3.6,3],[1,6.4],[.8,11],[-.8,11],[-1,6.4],[-3.6,3],[-9,1.6],[-5.8,-1.4],[-7.6,-6],[-2.4,-4.6]],OVAL=[[0,-8],[3.6,-3],[3.4,2],[0,8],[-3.4,2],[-3.6,-3]],PETALS=[[0,-6],[3,-2.6],[6,-1.6],[3.4,1.6],[3.8,5.4],[0,3.6],[-3.8,5.4],[-3.4,1.6],[-6,-1.6],[-3,-2.6]];
const shapeAt=(pts,x,y,k,r)=>{const c=Math.cos(r)*k,s=Math.sin(r)*k;return'M'+pts.map(([a,b])=>(x+a*c-b*s).toFixed(1)+' '+(y+a*s+b*c).toFixed(1)).join('L')+'Z'};
/** A lobed clump of leaves: no two bumps alike. */
const clump=(cx,cy,rx,ry,r)=>{const n=9+Math.floor(r()*4),o=r()*6,p=Array.from({length:n},(_,i)=>{const a=o+(i+r()*.55)*6.283/n,k=.84+r()*.26;return[cx+Math.cos(a)*rx*k,cy+Math.sin(a)*ry*k]});
 return'M'+p.map(v=>v.map(z=>z.toFixed(1)).join(' ')).map((v,i)=>{if(!i)return v;const q=Math.hypot(p[i][0]-p[i-1][0],p[i][1]-p[i-1][1])*.58;return`A${q.toFixed(1)} ${q.toFixed(1)} 0 0 1 ${v}`}).join('')+`A${(Math.hypot(p[0][0]-p[n-1][0],p[0][1]-p[n-1][1])*.58).toFixed(1)} ${(Math.hypot(p[0][0]-p[n-1][0],p[0][1]-p[n-1][1])*.58).toFixed(1)} 0 0 1 ${p[0].map(z=>z.toFixed(1)).join(' ')}Z`};
/** Branches, a dark mass behind, lighter clumps toward the light, then single leaves in and around them. */
function crown(cs,seed,d=1){const r=rng(seed*131+7),[R,Gr,Bl]=rgb(cs[0]),fall=R>Gr*1.25&&Bl<R*.62,pink=R>200&&Bl>140,pts=fall?MAPLE:pink?PETALS:OVAL,all=cs.concat(fall?['#f8c650','#e8683f']:[]),z=fall?.62:pink?.62:.66,out=all.map(()=>''),lit=[],glow=(h,k)=>fall?'#'+rgb(h).map((v,i)=>Math.round(v+([255,214,120][i]-v)*k).toString(16).padStart(2,'0')).join(''):shade(h,k);let far='';
 const M0=[[-30,-66,27,20],[28,-68,28,21],[-4,-94,34,25],[-46,-52,15,11],[45,-54,15,11]];
 for(let i=0;i<46*d;i++){const a=r()*6.283,k=.94+r()*.24;far+=shapeAt(pts,Math.cos(a)*55*k,-76+Math.sin(a)*42*k,z*(.8+r()*.6),r()*6.3)}
 let s=P(clump(0,-76,54,40,r)+far,shade(cs[0],-.24));
 M0.forEach(([x,y,a,b],i)=>{s+=P(clump(x,y,a,b,r),cs[i%cs.length])+P(clump(x-a*.22,y-b*.3,a*.6,b*.5,r),glow(cs[i%cs.length],.32))});
 for(let i=0;i<90*d;i++){const a=r()*6.283,k=Math.sqrt(r())*1.04,x=Math.cos(a)*56*k,y=-76+Math.sin(a)*42*k;out[Math.floor(r()*all.length)]+=shapeAt(pts,x,y,z*(.75+r()*.65),r()*6.3)}
 for(let i=0;i<22*d;i++){const a=2.2+r()*2.6,k=.3+r()*.6;lit.push(shapeAt(pts,Math.cos(a)*48*k,-80+Math.sin(a)*38*k,z*(.7+r()*.5),r()*6.3))}
 return s+out.map((p,i)=>P(p,shade(all[i],i%2?-.08:.06))).join('')+P(lit.join(''),glow(cs[cs.length-1],.6))}
const TRUNK=c=>P('M-8 1Q-3 -18 -5 -36Q-9 -52 -26 -64L-23 -67Q-9 -58 -2 -50Q0 -68 -5 -88L-1 -89Q5 -72 4 -52Q14 -60 25 -70L28 -67Q14 -52 7 -38Q5 -18 10 1Q4 -1 1 2Q-3 -1 -8 1Z',c);
const tree=(x,y,k,cs,trunk='#6b3f35')=>`<g ${tf(x,y,k)}>${TRUNK(trunk)}${crown(cs,Math.round(Math.abs(x*7+y*3+k*50))+1,k>1.6?1.7:1)}${P('M-5 -36Q-9 -50 -22 -60L-20 -62Q-8 -55 -1 -47ZM4 -50Q12 -56 20 -64L22 -62Q12 -50 6 -42Z',shade(trunk,-.1))}</g>`;
const byKey=k=>CARDS.find(c=>c.k===k),put=(k,o)=>Object.assign(byKey(k),o);
const pick=(s,...v)=>v[s];

// ---------------------------------------------------------------- 연속으로 들은 날: who walks the path, and on what
const bird=(a,b)=>P('M-15 -10Q-10 -25 6 -25Q15 -25 17 -17L24 -14 17 -12Q12 2 -5 -1L-34 -5Z',a)+P('M16 -17Q12 0 -3 -2Q2 -13 16 -17Z','#fff')+P('M-12 -9Q-2 -19 7 -11Q-4 -4 -20 -4Z',b)+C(11,-19,1.7,'#fff')+L('M-1 -1V7M4 -1V7',a,1.6);
const fox=P('M-14 -10Q-40 -8 -42 -26Q-38 -36 -28 -33Q-22 -22 -10 -21Z','#e8763a')+P('M-42 -26Q-38 -36 -28 -33Q-29 -26 -35 -21Z','#fff6ec')+P('M-16 -8Q-20 -24 -4 -26H10Q20 -24 18 -9L17 4H12L10 -8H-6L-9 4H-14Z','#e8763a')+P('M4 -26Q4 -42 12 -46L14 -40 22 -40 25 -47Q30 -36 27 -30L36 -24Q28 -17 18 -18Z','#e8763a')+P('M36 -24Q28 -17 18 -18L14 -12 8 -20Q20 -26 36 -24Z','#fff6ec')+C(24,-31,1.6,'#33202a')+C(35.5,-24,2,'#33202a')+P('M-14 0H-9V4H-14ZM12 0H17V4H12Z','#5b2c1f');
const frog=P('M-20 0Q-24 -14 -10 -17Q-6 -28 6 -26Q20 -24 19 -11Q18 0 6 1Z','#4fa64a')+P('M-20 0Q-28 -4 -24 -10Q-14 -16 -8 -6Q-8 1 -20 0Z','#3c8a3c')+P('M4 -2Q18 -2 19 -11Q12 -7 3 -9Z','#e4f3b6')+C(8,-27,5.5,'#4fa64a')+C(9,-28,3,'#fff')+C(10,-28,1.5,'#22302a')+L('M7 0l5 4M-14 0l-6 4','#3c8a3c',3);
const STREAK=[
 {ink:'#27396b',who:fox,sky:[[0,'#bccbec'],[.55,'#f0d7dd'],[1,'#fdeadb']],ground:[[0,'#fbfcff'],[.45,'#dce6f8'],[1,'#a9bfe4']]},
 {ink:'#6b2a49',who:bird('#6b4a5d','#8d6a7c'),sky:[[0,'#fbc9d6'],[.55,'#fde6e3'],[1,'#eef3dc']],ground:[[0,'#bfe3dc'],[.4,'#7cc3bf'],[1,'#3b8f93']]},
 {ink:'#0b4a45',who:frog,sky:[[0,'#7fd3e4'],[.55,'#c9eedd'],[1,'#fbf6c4']],ground:[[0,'#9ddccb'],[.35,'#4bab98'],[1,'#0f6460']]},
 {ink:'#5a2413',who:bird('#5a2e22','#8a4b34'),sky:[[0,'#f3b36b'],[.55,'#fbd9a0'],[1,'#fdecc8']],ground:[[0,'#e9a85a'],[.45,'#cf7a35'],[1,'#8a3b1c']]}];
put('stones',{make:(id,s)=>{const c=STREAK[s],r=rng(55+s);
  const st=Array.from({length:21},(_,i)=>{const p=i/20,k=1/(1+p*4.2);return{x:180+Math.sin(p*8.2+.5)*150*Math.pow(k,.8),y:296+298*k,s:k}});
  const hills=[P('M0 286Q60 214 120 258T240 238T360 262V330H0Z','#c3d0ec')+P('M60 246L104 218 128 240 116 246 104 236 92 248Z','#fff')+P('M0 306Q80 256 160 292T360 270V336H0Z','#e3eaf8'),
    P('M0 282Q60 222 128 262T250 246T360 268V320H0Z','#cfe0c0')+P('M0 300Q80 250 150 288T290 272T360 292V330H0Z','#a9cba4'),
    P('M0 278Q50 214 120 258T246 236T360 262V320H0Z','#8fcfae')+P('M0 300Q80 250 150 288T290 268T360 288V330H0Z','#56ad86'),
    P('M0 280Q60 216 128 258T250 240T360 264V320H0Z','#e08a4c')+P('M0 300Q80 250 150 288T290 270T360 290V330H0Z','#c4602f')][s];
  const back=[[[24,320,.62],[58,314,.5],[322,322,.66],[290,312,.46]].map(a=>pine(...a,'#5a75ad',1)).join(''),
    [[36,316,.62],[318,318,.7]].map(a=>tree(...a,['#ffb3c6','#ffc9d6','#ff9fb8'])).join(''),
    [[34,316,.62],[324,318,.7]].map(a=>tree(...a,['#2f8f6a','#3fa37a','#257a5b'],'#4b4a35')).join(''),
    [[36,316,.62],[318,318,.7]].map(a=>tree(...a,['#d9482b','#f08a2c','#f6b93b'])).join('')][s];
  const paw=(on)=>`<g opacity="${on}">${E(0,2,11,8,'#8199cf')}${[[-11,-6],[-4,-11],[4,-11],[11,-6]].map(([a,b])=>C(a,b,3.6,'#8199cf')).join('')}${L('M-11 5Q0 15 11 5','#ffffff',2)}</g>`;
  const pad=on=>E(3,8,43,13,'#0a4a48','opacity=".4"')+P('M0 2L36 -7A41 12.5 0 1 0 41 1Z',on?'#8fd069':'#3a8d6a')+(on?L('M0 2L-30 -4M0 2L-16 10M0 2L14 11M0 2L-4 -9','#c2ea9a',1.6):'');
  const stone=(on,a,b,d)=>E(3,9,44,13,'#00000030')+E(0,5,41,13.5,on?b:d)+E(0,0,41,12.5,on?a:d)+(on?E(-9,-2,20,5,'#ffffff80'):'');
  const step=(i,on)=>s===0?(on?`<g transform="translate(${i%2?11:-11} 0)">${paw(1)}</g>`:''):s===2?pad(on):s===1?stone(on,'#fff6ee','#c9a99f','#5d9c9d'):stone(on,'#f4e6cf','#a98a6c','#9c5a34');
  const floor=s===0?[[70,380,60],[300,410,70],[60,500,90],[310,560,80]].map(([x,y,w])=>L(`M${x-w/2} ${y}q${w/2} -9 ${w} 0`,'#ffffff',3,'opacity=".8"')).join(''):
    s===3?Array.from({length:74},(_,i)=>{const y=318+Math.pow(r(),.8)*318,k=.35+(y-318)/318*1.15;return`<g ${tf(r()*360,y,k,r()*360)} opacity=".9">${P(LEAF,LEAVES[i%4])}</g>`}).join(''):
    g('rip',[[60,350,40],[276,372,52],[90,436,70],[262,470,64],[60,540,90],[300,566,80]].map(([x,y,w])=>L(`M${x-w/2} ${y}q${w/4} -4 ${w/2} 0t${w/2} 0`,'#ffffff',1.6,'opacity=".45"')).join(''));
  const front=[pine(-2,664,2,'#3d5793',1)+pine(368,668,1.7,'#46619e',1),
    L('M-10 560Q40 566 74 600M20 566Q34 548 58 546M376 520Q330 536 300 580M344 538Q330 520 306 520','#7a4a4c',5)+[[74,600],[58,546],[30,566],[46,582],[12,556],[300,580],[306,520],[330,540],[346,526],[318,562]].map(([x,y],i)=>blossom(x,y,.95+(i%3)*.2)).join(''),
    [[44,560],[318,516]].map(([x,y],i)=>`<g ${tf(x,y,1.1-i*.3)}>${E(0,8,34,10,'#0a4a48','opacity=".35"')}${E(0,4,34,10,'#5fb75d')}${[-34,-17,0,17,34].map(a=>`<path d="M0 0Q-9 -14 0 -30Q9 -14 0 0Z" fill="${a%34?'#ffd0dd':'#ff9fbb'}" transform="rotate(${a*1.5})"/>`).join('')}${C(0,-4,4,'#ffe08a')}</g>`).join('')+L('M10 646Q16 570 30 520M-2 646Q0 590 -8 540M352 646Q348 590 336 548','#0d5b52',4),
    `<g ${tf(20,612,2.6,20)}>${P(LEAF,'#d9482b')}</g><g ${tf(338,590,2.2,-30)}>${P(LEAF,'#f6b93b')}</g><g ${tf(62,634,1.9,70)}>${P(LEAF,'#f08a2c')}</g>`][s];
  return{ink:c.ink,svg:`<defs>${grad(id+'s',c.sky)}${grad(id+'w',c.ground)}${grad(id+'g',[[0,'#fffaea',.95],[1,'#fffaea',0]],1)}</defs>`+B(0,0,360,330,`url(#${id}s)`)+C(180,258,116,`url(#${id}g)`)+C(180,258,s===2?42:35,'#fffaea')+hills+back+B(0,304,360,340,`url(#${id}w)`)+floor+
   st.map((p,i)=>[p,i]).reverse().map(([p,i])=>`<g transform="translate(${p.x} ${p.y}) scale(${p.s})"><g data-k="s${i}" opacity="0">${step(i,true)}</g><g data-k="d${i}">${step(i,false)}</g></g>`).join('')+
   g('bird',c.who)+front+air(s,s===2?14:s===0?46:20)+T(180,116,16.5,'하루도 빠짐없이',c.ink)+T(180,166,46,'21일 연속',c.ink,R,'middle','data-k="v"'),st}},
frame(q,u,t,o,el,s){const Z=Math.min(20,DT.streak.n-1),x=span(u,.05,.74)*Z,i=Math.min(Z,Math.floor(x+1e-6)),f=x-i,n=Math.min(Z,i+1),a=o.st[i],b=o.st[n],k=cl(f*1.7),z=mix(a.s,b.s,k),m=Math.max(.44,z)*(s===0?1.25:1.15);
  o.st.forEach((_,j)=>{const on=s===0?j<i||(j===i&&k>.3):j<=i||(j===n&&k>=1);q['s'+j].setAttribute('opacity',on?1:0);q['d'+j].setAttribute('opacity',on?0:1)});
  q.v.textContent=daysRow(dayAt(k>=1?n:i,Z));q.bird.setAttribute('transform',`translate(${mix(a.x,b.x,k)} ${mix(a.y,b.y,k)-Math.sin(k*Math.PI)*(s===0?12:34)*z-4*z}) scale(${(b.x<a.x?-1:1)*m} ${m})`);
  if(q.rip)q.rip.setAttribute('transform',`translate(${Math.sin(t*.8)*7} 0)`);airMove(q,t,s,s===2?14:s===0?46:20)}});

// ---------------------------------------------------------------- 오랜만에 다시 들은 곡: how the song comes back
const beach=byKey('bottle'),beachMake=beach.make,beachFrame=beach.frame;
const AGAIN=[
 id=>({ink:'#27396b',svg:`<defs>${grad(id+'s',[[0,'#a9bfe6'],[.5,'#dfe4f3'],[1,'#fdeee6']])}${grad(id+'g',[[0,'#ffffff'],[1,'#b9cbea']])}${grad(id+'r',[[0,'#ee5a45'],[1,'#b52d26']])}</defs>`+B(0,0,360,640,`url(#${id}s)`)+P('M0 372Q80 318 170 352T360 336V470H0Z','#cfdaf0')+[[28,398,.95],[74,390,.7],[306,396,.9],[342,402,1.15],[266,386,.6]].map(a=>pine(...a,'#6a83b8',1)).join('')+
  P('M-5 412Q90 380 190 404T365 396V645H-5Z',`url(#${id}g)`)+[24,64,296,336].map(x=>B(x-6,432,12,62,'#8a5b46',2)+P(`M${x-9} 434Q${x} 420 ${x+9} 434Z`,'#fff')).join('')+B(-5,446,88,9,'#9c6a52')+B(278,446,90,9,'#9c6a52')+B(-5,442,88,6,'#fff',3)+B(278,442,90,6,'#fff',3)+
  E(184,578,96,15,'#8ea5d2','opacity=".55"')+B(172,430,24,148,'#7a4a3a',2)+B(172,430,8,148,'#94614c',2)+
  P('M96 440V372Q96 326 142 326H222Q268 326 268 372V440Z',`url(#${id}r)`)+P('M96 440V372Q96 326 142 326T188 372V440Z','#8f211d')+P('M106 432V374Q106 337 142 337T178 374V432Z','#4b1216')+
  P('M88 372Q88 316 142 314H222Q276 316 276 366Q262 356 250 364Q238 374 224 362Q206 352 190 366Q176 378 164 362Q150 338 126 352Q100 366 104 380Q94 384 88 372Z','#ffffff')+P('M120 330Q160 318 226 324Q160 324 120 330Z','#dbe6fa')+
  g('flag',B(-3,-54,6,58,'#ffd25e',2)+B(-3,-56,30,20,'#ffd25e',2),'transform="translate(238 396)"')+
  g('letter',B(-46,-30,92,60,'#fff8e9',4,'stroke="#e6d5bb" stroke-width="1.5"')+L('M-44 -28L0 6 44 -28','#e0c9a6',2)+C(0,8,14,'#e2583e')+T(0,14,16,'♪','#fff'))+
  P('M96 440H188V432H106V374Q106 337 142 337V326Q96 326 96 372Z','#c43a30','data-k="lip"')+P('M150 578Q184 556 222 578Q240 590 184 592T150 578Z','#fff')+air(0,44,4)+T(180,112,16.5,'오랜만에 다시 들은 곡','#27396b')+T(180,162,46,'121일 만에','#27396b',R,'middle','data-k="v"')+g('song',T(180,197,17,'종이비행기 · 해질녘','#27396b'))}),
 id=>({ink:'#5c2446',svg:`<defs>${grad(id+'s',[[0,'#ffc3d0'],[.5,'#ffe6dc'],[1,'#f3f4d2']])}${grad(id+'g',[[0,'#c6dd8c'],[1,'#6fae62']])}</defs>`+B(0,0,360,640,`url(#${id}s)`)+C(84,300,34,'#fffbe8')+P('M0 372Q70 316 150 350T360 326V460H0Z','#cfe3a8')+tree(300,392,1.25,['#ffb3c6','#ffcbd8','#ff9fb8'])+tree(54,388,.7,['#ffb3c6','#ffcbd8','#ff9fb8'])+P('M-5 400Q90 366 190 392T365 380V645H-5Z',`url(#${id}g)`)+P('M-5 520Q120 486 365 540V645H-5Z','#5d9f58','opacity=".55"')+
  Array.from({length:40},(_,i)=>{const x=(i*97)%360,y=430+(i*61)%200,k=.5+(y-430)/230;return`<g ${tf(x,y,k)}>${L('M0 0V9','#4c8a4a',1.6)}${C(0,-2,4,i%3?'#fff8e9':'#ffd25e')}${C(0,-2,1.7,i%3?'#ffc93c':'#e2583e')}</g>`}).join('')+
  L('M-20 246C70 210 120 330 210 290S250 380 186 470','#ffffff',2.4,'stroke-dasharray="1 9" data-k="trail"')+E(0,0,76,9,'#33663a','data-k="sh"')+
  g('plane',P('M-86 -16L88 0 -52 26 -38 6Z','#ffffff')+P('M-86 -16L88 0 -38 6Z','#fff6ec')+P('M-38 6L88 0 -52 26Z','#dfcbd6')+P('M-52 26L-38 6 -22 14Z','#b795ab')+`<g transform="translate(-16 -4) rotate(4)">${T(0,4,15,'♪','#e2583e')}</g>`)+
  L('M376 214Q330 232 292 226M340 228Q326 250 304 254','#7a4a4c',5)+[[292,226],[304,254],[318,230],[340,226],[352,216],[326,244]].map(([x,y],i)=>blossom(x,y,1+(i%3)*.2)).join('')+air(1,20,4)+T(180,112,16.5,'오랜만에 다시 들은 곡','#5c2446')+T(180,162,46,'121일 만에','#5c2446',R,'middle','data-k="v"')+g('song',T(180,197,17,'종이비행기 · 해질녘','#5c2446'))}),
 beachMake,
 id=>({ink:'#5a2413',svg:`<defs>${grad(id+'t',[[0,'#f6cf93'],[1,'#d98c4a']])}${grad(id+'p',[[0,'#fffaf0'],[1,'#f3e2c4']])}</defs>`+B(0,0,360,640,`url(#${id}t)`)+[236,318,402,488,570].map((y,i)=>L(`M-5 ${y}Q120 ${y+(i%2?7:-7)} 365 ${y+2}`,'#b86a30',1.6,'opacity=".45"')).join('')+
  `<g transform="translate(180 412) rotate(-5)">${B(-158,-112,322,238,'#7a3b1e30',10)}${B(-160,-120,320,236,'#a4392a',9)}${P('M0 -108Q-70 -122 -150 -108V102Q-70 88 0 104Z',`url(#${id}p)`)}${P('M0 -108Q70 -122 150 -108V102Q70 88 0 104Z',`url(#${id}p)`)}${[-66,-46,-26,-6,14,34,54].map((y,i)=>L(`M-134 ${y}Q-80 ${y-7} -22 ${y+2}`,'#d9c09a',2,i===6?'stroke-dasharray="58 400"':'')).join('')}`+
  g('lf',`<g transform="translate(76 -6) rotate(16) scale(6)">${P(LEAF,'#d9482b')}<path d="M0 10V-6M0 3L6 0M0 3L-6 0M0 -1L4 -4M0 -1L-4 -4" stroke="#ffd0a0" stroke-width=".5" fill="none" stroke-linecap="round"/></g>`)+
  g('page',P('M0 -108Q70 -122 150 -108V102Q70 88 0 104Z','#fff6e4','stroke="#e4cfa9" stroke-width="1.2"')+[-66,-46,-26,-6,14,34,54].map(y=>L(`M22 ${y+2}Q80 ${y-7} 134 ${y}`,'#d9c09a',2)).join(''))+L('M0 -108V104','#c9a878',2.4)+`</g>`+
  `<g transform="translate(306 252)">${E(6,8,50,48,'#7a3b1e40')}${C(0,0,48,'#fff8ee')}${C(0,0,48,'none','stroke="#ecd9bd" stroke-width="3"')}${C(0,0,32,'#fff')}${C(0,0,27,'#8a4a26')}${P('M-12 -6Q0 -20 12 -6Q8 8 0 12Q-8 8 -12 -6Z','#e9c08e')}</g>`+
  `<g ${tf(38,604,3,-24)}>${P(LEAF,'#f08a2c')}</g><g ${tf(326,612,2.4,30)}>${P(LEAF,'#f6b93b')}</g>`+air(3,9,4)+T(180,112,16.5,'오랜만에 다시 들은 곡','#5a2413')+T(180,162,46,'121일 만에','#5a2413',R,'middle','data-k="v"')+g('song',T(180,197,17,'종이비행기 · 해질녘','#5a2413'))})];
put('bottle',{make:(id,s)=>AGAIN[s](id),
frame(q,u,t,o,el,s){if(s===2)return beachFrame(q,u,t);const k=ease(span(u,.05,.6));q.v.textContent=afterDays(Math.round(DT.again.days*ease(span(u,.05,.62))));q.song.setAttribute('opacity',span(u,.6,.7));
  if(s===0){const p=span(u,.05,.52),e=ease(p);q.letter.setAttribute('transform',`translate(${mix(-40,143,e)} ${mix(230,398,e)-Math.sin(p*Math.PI)*26}) rotate(${mix(-28,-4,e)+Math.sin(t*3)*4*(1-p)}) scale(${mix(1.15,.74,e)})`);q.flag.setAttribute('transform',`translate(238 396) rotate(${mix(88,0,ease(span(u,.5,.62)))})`);airMove(q,t,0,44,4)}
  if(s===1){const p=span(u,.05,.62),e=1-Math.pow(1-p,1.7),A=[-20,246],B1=[70,210],C1=[120,330],D=[210,290];let x,y;if(e<.6){const v=e/.6,w=1-v;x=w*w*w*A[0]+3*w*w*v*B1[0]+3*w*v*v*C1[0]+v*v*v*D[0];y=w*w*w*A[1]+3*w*w*v*B1[1]+3*w*v*v*C1[1]+v*v*v*D[1]}else{const v=(e-.6)/.4;x=mix(210,184,v)+Math.sin(v*Math.PI)*34;y=mix(290,492,v)}
    q.plane.setAttribute('transform',`translate(${x} ${y}) rotate(${mix(-14,8,e)+Math.sin(t*2)*5*(1-p)}) scale(${mix(.42,1.25,e)})`);q.trail.setAttribute('opacity',.9*p);q.sh.setAttribute('transform',`translate(188 526) scale(${.4+.8*e})`);q.sh.setAttribute('opacity',.45*span(e,.6,1));airMove(q,t,1,20,4)}
  if(s===3){const p=ease(span(u,.18,.5));q.page.setAttribute('transform',`scale(${Math.max(-.985,1-2*p)} 1)`);q.lf.setAttribute('transform',`translate(0 ${-3*Math.sin(t*1.4)*p})`);airMove(q,t,3,9,4)}}});

// ---------------------------------------------------------------- 시간대: the same building in the season's night
const W0=byKey('window'),wMake=W0.make,wFrame=W0.frame;
put('window',{make:(id,s)=>{const o=wMake(id);let v=o.svg;
  const day=[[[0,'#38477f'],[.5,'#7f86b8'],[.8,'#dcb7c4'],[1,'#f3d6cc']],[[0,'#4a2a63'],[.45,'#a1557f'],[.78,'#f19aa2'],[1,'#ffd0b8']],[[0,'#123a63'],[.45,'#2a7a8e'],[.78,'#f0a679'],[1,'#ffd58f']],[[0,'#43203f'],[.45,'#97434a'],[.78,'#ea8a48'],[1,'#fbc56c']]][s],
    night=[[[0,'#121b3f'],[.6,'#2b3a70'],[1,'#5468a0']],[[0,'#1d1036'],[.6,'#432456'],[1,'#7a3f68']],[[0,'#06192e'],[.6,'#0e3a4d'],[1,'#1d6266']],[[0,'#1c0f22'],[.6,'#431f2e'],[1,'#7c3a30']]][s],
    far=['#5c6ca0','#6b3a6b','#1b4f60','#6b3038'][s];
  v=v.replace(/<defs>[\s\S]*?<\/linearGradient><linearGradient[\s\S]*?<\/linearGradient>/,`<defs>${grad(id+'s',day)}${grad(id+'n',night)}`).replace(/#4b3577/g,far);
  const snow=s===0?B(42,250,276,13,'#f4f8ff',6)+P('M78 222L107 201 136 222Q128 226 120 221T100 222T78 222Z','#f4f8ff')+Array.from({length:35},(_,i)=>B(71+(i%5)*45,325+Math.floor(i/5)*50,35,4.5,'#e8effc',2)).join(''):'';
  const foot=[P('M0 602Q60 586 130 600T280 594T360 602V640H0Z','#eef3ff')+pine(26,616,1.15,'#3c4f86',1)+pine(338,618,1.3,'#3c4f86',1),tree(24,622,1.25,['#ff9db8','#ffb9ca','#f07f9f'],'#4a2838')+tree(342,624,1.35,['#ff9db8','#ffb9ca','#f07f9f'],'#4a2838'),tree(22,622,1.2,['#17594f','#1f6e5d','#124a44'],'#10302f')+tree(344,624,1.35,['#17594f','#1f6e5d','#124a44'],'#10302f'),tree(24,622,1.25,['#d9482b','#f08a2c','#f6b93b'],'#3b1c1c')+tree(342,624,1.35,['#d9482b','#f08a2c','#f6b93b'],'#3b1c1c')+[60,110,170,230,290].map((x,i)=>`<g ${tf(x,624,1.3,x)}>${P(LEAF,LEAVES[i%4])}</g>`).join('')][s];
  const cut=v.lastIndexOf('<rect x="0" y="606"'),end=v.indexOf('/>',cut)+2;v=v.slice(0,end)+snow+foot+air(s,[44,20,18,14][s],6)+v.slice(end);
  return{...o,svg:v}},
frame(q,u,t,o,el,s){wFrame(q,u,t,o);airMove(q,t,s,[44,20,18,14][s],6)}});

// ---------------------------------------------------------------- 나라: what lies outside the plane's window
const PL=byKey('plane'),pMake=PL.make,pFrame=PL.frame;
put('plane',{make:(id,s)=>{const o=pMake(id);let v=o.svg;const w=[['#7f9bd1','#c9d8f2','#5d78b3','#27396b'],['#f9a9b9','#ffdcd9','#e07f95','#5c2446'],['#ffd05c','#ffe9a8','#e6a92f','#5a3410'],['#d8683a','#f5b377','#b0482a','#4d1a10']][s],
    sky=[[[0,'#274a86'],[.5,'#8db4de'],[.85,'#e9e4f0'],[1,'#fbe7e2']],[[0,'#6f8fd0'],[.5,'#f3b9cf'],[.85,'#ffe3d6'],[1,'#fff0dc']],[[0,'#0e6fc0'],[.5,'#4fc0e8'],[.8,'#c9f1ef'],[1,'#c9f1ef']],[[0,'#5a3a7a'],[.45,'#d9626a'],[.8,'#fbb55f'],[1,'#ffe09a']]][s],cloud=[['#d7e2f5','#eef4ff'],['#ffc2d1','#ffdfe6'],['#e2f7f6','#ffffff'],['#f59a63','#ffcf96']][s];
  v=v.replace(/<defs>[\s\S]*?<clipPath/,`<defs>${grad(id+'w',[[0,w[0]],[1,w[1]]])}${grad(id+'s',sky)}<clipPath`).replace(/#e97b68|#e07f6e/g,w[2]).replace(/#4d1830/g,w[3]).replace(/#ffe3cf/g,cloud[0]).replace(/#fff6ec/g,cloud[1]);
  const range=(a,b,c)=>[0,420].map(x=>`<g transform="translate(${x} 0)">${a(b,c)}</g>`).join('');
  const land=s===0?range(()=>P('M-10 400L30 316 58 344 102 286 150 350 186 312 236 372 280 300 330 352 372 310 410 400Z','#8fa8d6')+P('M30 316L46 332 36 334 26 326ZM102 286L128 320 112 314 102 324 90 312 80 316ZM186 312L204 334 190 330 176 324ZM280 300L304 326 290 322 278 332 262 324ZM372 310L388 340 372 332 356 326Z','#ffffff')):
    s===2?B(-10,322,900,120,'#1590b8')+range(()=>[[90,346,34],[230,338,24],[350,356,40]].map(([x,y,a])=>E(x,y+3,a+8,8,'#7fe0dc')+E(x,y+1,a,6,'#ffe6a8')+P(`M${x-a*.7} ${y}Q${x-a*.2} ${y-15} ${x+a*.15} ${y-7}T${x+a*.7} ${y}Z`,'#2f9a5f')).join('')):
    s===3?range(()=>P('M-10 400V346Q40 300 90 336T190 322T290 334T410 346V400Z','#b5432c')+P('M-10 400V366Q60 332 130 358T270 350T410 366V400Z','#7c2a2a')):'';
  v=v.replace('<g data-k="c1"',g('land',land)+(s===2?'<g display="none" data-k="c1"':'<g data-k="c1"')).replace('<g data-k="wing"',(s===2?'':air(s,s===0?26:9,8))+'<g data-k="wing"');
  return{ink:w[3],svg:v}},
frame(q,u,t,o,el,s){pFrame(q,u,t);q.land.setAttribute('transform',`translate(${-(t*6%420)} -30)`);if(s!==1){q.c2.setAttribute('transform',`translate(${-(t*20%420)} 26)`);q.c3.setAttribute('transform',`translate(${-(t*44%420)} 34)`)}if(s!==2)airMove(q,t,s,s===0?26:9,8)}});

// ---------------------------------------------------------------- 앨범: the shelf dressed for the season (the sleeve is the real cover in the app)
const AL=byKey('album'),aMake=AL.make,aFrame=AL.frame;
const COVER=[id=>B(-101,-101,202,202,'#2b3f7a')+C(44,-46,24,'#fff3cf')+Array.from({length:26},(_,i)=>C((i*61)%196-98,(i*37)%130-98,1+(i%3)*.7,'#fff')).join('')+P('M-101 34Q-40 4 20 28T101 18V101H-101Z','#dbe6fa')+P('M-101 62Q-20 36 101 66V101H-101Z','#f6f9ff')+pine(-52,58,.95,'#1b2b5c',1)+pine(-20,64,.62,'#253a72',1)+B(30,24,40,30,'#c8432b')+P('M22 28L50 4 78 28Z','#fff')+B(44,34,12,20,'#ffd98a'),
 id=>B(-101,-101,202,202,'#ffd9de')+C(-40,-40,30,'#fff6dc')+P('M-101 40Q-30 6 40 34T101 26V101H-101Z','#a9cf86')+P('M-101 66Q0 44 101 70V101H-101Z','#6fae62')+[[-62,58,1.5,'#e2583e'],[-22,66,1.9,'#ffc93c'],[22,60,1.6,'#f07f9f'],[62,68,2,'#e2583e']].map(([x,y,k,c])=>`<g ${tf(x,y,k)}>${L('M0 0V22','#3f7d45',2.2)}${P('M0 20Q-9 14 -10 4Q-3 8 0 20Z','#4f9450')}${P('M-8 -14L-4 -8 0 -16 4 -8 8 -14Q10 3 0 3T-8 -14Z',c)}</g>`).join(''),
 null,
 id=>B(-101,-101,202,202,'#f7bd6c')+B(-101,-101,202,70,'#f3a757')+C(40,-32,27,'#fff0c4')+P('M-101 6Q-64 -26 -28 -6T40 -12T101 2V40H-101Z','#dd8648')+P('M-101 18Q-40 -4 20 14T101 8V44H-101Z','#b9592f')+B(-101,34,202,44,'#d98a4c')+[40,48,57,66].map((y,i)=>L(`M${-70+i*22} ${y}h${52-i*8}M${30-i*6} ${y+4}h${30+i*5}`,'#ffe2ac',1.6,'opacity=".7"')).join('')+P('M-101 62Q-40 48 16 66T101 72V101H-101Z','#7a2c1b')+`<g ${tf(-34,74,1.18)}>${TRUNK('#3d1712')}${crown(['#c4381f','#e06a2b','#f0a53a'],5,1.5)}</g>`+Array.from({length:26},(_,i)=>`<path d="${shapeAt(MAPLE,-90+(i*37)%186,80+(i*13)%18,.55+(i%3)*.16,i)}" fill="${LEAVES[i%4]}"/>`).join('')+L('M101 -92Q66 -88 40 -72M72 -87Q60 -74 58 -62','#4a1f12',2.6)+[[40,-72,1.7,2.6,0],[60,-60,1.9,3.4,1],[76,-80,1.8,.4,2],[92,-72,1.6,1.5,0],[56,-88,1.4,5.5,2]].map(([x,y,k,r,c])=>P(shapeAt(MAPLE,x,y+6,k,r),LEAVES[c])).join('')];
const SHELF=[['#2f5a55','#3c6f67','#24473f','#1d3a35',ivory,'하얀 밤'],['#f3a3b3','#f8bfc6','#e88b9f','#d3738a','#5c2446','봄의 안부'],0,['#a94a2a','#c0613a','#8a3820','#6f2b18',ivory,'낙엽 편지']];
put('album',{make:(id,s)=>{const o=aMake(id);if(s===2)return o;let v=o.svg;const c=SHELF[s];
  v=v.replace(/#f5b83d/g,c[0]).replace(/#f9c95c/g,c[1]).replace(/#e9a227/g,c[2]).replace(/#c9851b/g,c[3]).replace(/#4a1f12/g,c[4]);
  const a=v.indexOf(`<g clip-path="url(#${id}c)">`)+`<g clip-path="url(#${id}c)">`.length,b=v.indexOf('</g><path d="M-101 -101H101L-101 60Z"',a);v=v.slice(0,a)+cover(DT.album,COVER[s](id))+v.slice(b);
  const deco=s===0?L('M-5 92Q60 150 130 104T260 108T365 88','#173029',2)+[[22,111],[60,124],[98,120],[134,103],[172,113],[212,121],[250,112],[292,101],[332,98]].map(([x,y],i)=>`<g data-k="l${i}">${C(x,y+7,11,'#ffe08a','opacity=".28"')}${E(x,y+7,4.4,6.4,['#ffe08a','#ff8a70','#ffe9c0'][i%3])}</g>`).join(''):
   L('M372 96C320 92 270 120 214 108S140 138 112 130M300 104Q282 136 250 146M226 110Q206 82 178 82',s===1?'#7a4a4c':'#4a1f12',4)+[[112,130],[134,128],[158,116],[250,146],[272,132],[178,82],[204,92],[236,112],[296,106],[328,98],[284,120]].map(([x,y],i)=>s===1?blossom(x,y,.85+(i%3)*.2):`<g ${tf(x,y+4,1.5+(i%3)*.3,i*50)}>${P(LEAF,LEAVES[(i+1)%3])}</g>`).join('');
  v=v.replace('<g data-k="disc" >',deco+(s===0?'':`<svg x="0" y="0" width="360" height="398" style="width:360px;height:398px">${air(s,8,12)}</svg>`)+'<g data-k="disc" >');return{ink:c[4],svg:v}},
frame(q,u,t,o,el,s){aFrame(q,u,t);if(s===0)for(let i=0;i<9;i++)q['l'+i].setAttribute('opacity',(.55+.45*Math.sin(t*2+i*1.9)).toFixed(2));else if(s!==2)airMove(q,t,s,8,12)}});

