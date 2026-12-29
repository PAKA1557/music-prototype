// The eight proposed cards. Each entry makes its own SVG (360 x 640) and a frame(u, t): u is the card's progress 0..1, t seconds.
const G='"IBM Plex Sans KR",sans-serif',H='"Black Han Sans",sans-serif',R='"Nanum Myeongjo",serif';
const cl=v=>Math.max(0,Math.min(1,v)),ease=v=>1-Math.pow(1-cl(v),3),mix=(a,b,k)=>a+(b-a)*k,span=(u,a,b)=>cl((u-a)/(b-a));
const rng=s=>()=>(s=(s*16807)%2147483647)/2147483647;
/** Black Han Sans has no kana or kanji: the phone's own heaviest ones stand in. */
const HB=LA===2?900:400;
const TR=(x,y,s,str,c,f=G,a='middle',x2='')=>`<text x="${x}" y="${y}" font-size="${s}" fill="${c}" font-family='${f}' font-weight="${f===R?800:f===H?HB:700}" text-anchor="${a}" ${x2}>${str}</text>`;
const T=(x,y,s,t,c,f,a,e)=>TR(x,y,s,W(t),c,f,a,(e||'')+from(t));
/** Marks a listener's own word with the design's one, whose room it has to fit. */
const from=t=>typeof t==='string'&&(t in NOW||LA&&SAY[t])?` data-w="${esc(t)}"`:'';
const P=(d,c,x='')=>`<path d="${d}" fill="${c}" ${x}/>`,L=(d,c,w,x='')=>`<path d="${d}" fill="none" stroke="${c}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" ${x}/>`;
const C=(x,y,r,c,e='')=>`<circle cx="${x}" cy="${y}" r="${r}" fill="${c}" ${e}/>`,E=(x,y,a,b,c,e='')=>`<ellipse cx="${x}" cy="${y}" rx="${a}" ry="${b}" fill="${c}" ${e}/>`;
const B=(x,y,w,h,c,r=0,e='')=>`<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="${c}" ${e}/>`;
const grad=(id,cs,rad)=>rad?`<radialGradient id="${id}">${cs.map(([o,c,a=1])=>`<stop offset="${o}" stop-color="${c}" stop-opacity="${a}"/>`).join('')}</radialGradient>`:`<linearGradient id="${id}" x2="0" y2="1">${cs.map(([o,c,a=1])=>`<stop offset="${o}" stop-color="${c}" stop-opacity="${a}"/>`).join('')}</linearGradient>`;
const g=(id,inner,x='')=>`<g ${id?`data-k="${id}"`:''} ${x}>${inner}</g>`;
const ivory='#fff8e9',K='#181818';

// a pen line: the exact path walked in small steps with a little unsteadiness; three drawings of it take turns
const ruler=document.createElementNS('http://www.w3.org/2000/svg','path');
function hand(d,seed,amp=.8){
  if(d.lastIndexOf('M')>0)return d.split(/(?=M)/).map((p,i)=>hand(p,seed+i,amp)).join('');   // separate strokes stay separate
  ruler.setAttribute('d',d);const n=ruler.getTotalLength(),r=rng(seed*7919+13),a=[r()*9,r()*9,r()*9,r()*9],out=[];
  for(let s=0,m=Math.max(2,Math.ceil(n/5));s<=m;s++){const p=ruler.getPointAtLength(n*s/m),q=n*s/m;
    out.push((p.x+amp*(Math.sin(q/9+a[0])+.6*Math.sin(q/3.7+a[1]))).toFixed(1)+' '+(p.y+amp*(Math.sin(q/8+a[2])+.6*Math.sin(q/4.1+a[3]))).toFixed(1))}
  return 'M'+out.join('L');
}
const boil=draw=>[1,2,3].map(s=>g('b'+s,draw((d,w=2.8,c=K)=>L(hand(d,s*31+d.length),c,w),(d,c,w=2.8)=>P(hand(d,s*17+d.length)+'Z',c,`stroke="${K}" stroke-width="${w}" stroke-linejoin="round"`)),s>1?'visibility="hidden"':'')).join('');
const doodle=(sheet,draw,j1,j2,note,label,value,detail,size=48)=>id=>({ink:K,svg:B(0,0,360,640,sheet)+draw(id)+
  g('joke',T(28,434,37,j1,K,H,'start')+T(28,478,37,j2,K,H,'start')+T(29,522,16.5,note,K,G,'start','style="font-weight:400"'))+
  g('res',T(29,406,17,label,K,G,'start')+T(27,462,size,value,K,H,'start')+T(29,510,16.5,detail,K,G,'start','style="font-weight:400"'))});
const doodleFrame=(q,u,t)=>{const o=span(u,.435,.508),i=span(u,.505,.61);
  q.joke.setAttribute('opacity',cl(span(u,.02,.08))*(1-o));q.joke.setAttribute('transform',`translate(${-26*o*o} 0)`);
  q.res.setAttribute('opacity',i);q.res.setAttribute('transform',`translate(0 ${18*(1-ease(i))})`);
  const b=1+Math.floor(t*4)%3;for(let s=1;s<4;s++)q['b'+s].setAttribute('visibility',s===b?'visible':'hidden')};

const CARDS=[
{k:'window',mood:1,name:'가장 오래 들은 시간대',make:id=>{
  const r=rng(77),win=[];let far='',near='';
  for(let x=-8;x<360;){const w=26+r()*30,h=70+r()*110;far+=B(x,470-h,w+1,h+200,'#4b3577');for(let i=0;i<3;i++)if(r()>.4)far+=B(x+6+r()*(w-14),478-h+r()*60,4,5,'#f3b98a88');x+=w}
  for(let row=0;row<7;row++)for(let c=0;c<5;c++){const me=row===2&&c===3,x=72+c*45,y=292+row*50;win.push({off:me?9:.1+r()*.55});
    near+=B(x,y,33,36,'#120c28',3)+g('w'+(win.length-1),B(x,y,33,36,me?'#ffd98a':['#ffcf78','#f7b267','#ffe2a6'][Math.floor(r()*3)],3)+B(x+15.5,y,2,36,'#6b4a5d')+(r()>.55&&!me?P(`M${x} ${y}h12q-2 18 -12 26z`,'#d98d55'):''));}
  const hx=72+3*45+16.5,hy=292+2*50;
  return{ink:ivory,svg:`<defs>${grad(id+'s',[[0,'#231a52'],[.45,'#5b3b86'],[.78,'#d9787a'],[1,'#f6b48a']])}${grad(id+'n',[[0,'#0f0c2e'],[.6,'#2a1d58'],[1,'#4a2f6d']])}${grad(id+'g',[[0,'#ffd98a',.55],[1,'#ffd98a',0]],1)}</defs>`+
  B(0,0,360,640,`url(#${id}s)`)+B(0,0,360,640,`url(#${id}n)`,0,'data-k="night"')+g('stars',Array.from({length:46},()=>C(r()*360,r()*300,.5+r()*1,'#fff3d2')).join(''))+
  g('moon',P('M16 -20A26 26 0 1 0 22 18A21 21 0 1 1 16 -20Z','#ffe9b8'))+far+
  B(52,268,256,400,'#1b1338')+B(46,258,268,14,'#271b4c',2)+P('M52 268h40v400h-40z','#241945')+B(84,222,46,36,'#1b1338',3)+P('M80 222L107 204 134 222Z','#271b4c')+L('M262 258V206M250 218H274M254 210H270','#1b1338',3)+near+
  C(hx,hy+16,64,`url(#${id}g)`,'data-k="glow"')+g('me',P('M-15 20Q-13 7 0 7T15 20Z','#33204f')+C(0,-1,8,'#33204f')+L('M-9 -1A9.5 9.5 0 0 1 9 -1','#e2583e',2.6)+B(-11.5,-4,4.5,9,'#e2583e',2)+B(7,-4,4.5,9,'#e2583e',2))+
  g('n1',T(0,0,18,'♪','#ffe2a6'))+g('n2',T(0,0,14,'♫','#ffe2a6'))+B(0,606,360,40,'#110b26')+
  T(180,116,16.5,'가장 오래 들은 시간대','#ffe2c2')+T(180,166,46,'오후 11시',ivory,R,'middle','data-k="v"'),win,hx,hy}},
 frame(q,u,t,o){const k=span(u,.06,.68),h=Math.min(4,Math.floor(k*5));q.v.textContent=hour((DT.hour.h+20+h)%24);
  q.night.setAttribute('opacity',ease(k)*.93);q.stars.setAttribute('opacity',k);q.moon.setAttribute('transform',`translate(${mix(296,302,k)} ${mix(300,226,ease(k))})`);
  o.win.forEach((w,i)=>q['w'+i].setAttribute('opacity',1-span(u,w.off,w.off+.025)));q.glow.setAttribute('opacity',.35+.65*k+.08*Math.sin(t*2));
  q.me.setAttribute('transform',`translate(${o.hx} ${o.hy+16+Math.abs(Math.sin(t*3.4))*1.6}) rotate(${Math.sin(t*3.4)*5})`);
  [['n1',0],['n2',.5]].forEach(([n,d])=>{const p=(t/3+d)%1;q[n].setAttribute('transform',`translate(${o.hx+22+p*26+Math.sin(p*8)*5} ${o.hy+6-p*70})`);q[n].setAttribute('opacity',Math.sin(p*Math.PI)*span(u,.3,.5))})}},

{k:'stones',mood:1,name:'연속으로 들은 날',make:id=>{
  const st=Array.from({length:21},(_,i)=>{const p=i/20,s=1/(1+p*4.2);return{x:180+Math.sin(p*8.2+.5)*150*Math.pow(s,.8),y:296+298*s,s}});
  const reed=(x,d,s)=>g('',L(`M0 0Q${6*d} -70 ${20*d} -128`,'#0d4a50',4)+L(`M-9 0Q${-6*d} -50 ${-16*d} -92M9 0Q${22*d} -44 ${40*d} -80`,'#14595d',4)+P(`M${15*d} -122Q${13*d} -146 ${24*d} -158Q${31*d} -142 ${25*d} -121Z`,'#7b4a35'),`transform="translate(${x} 646) scale(${s})"`);
  return{ink:'#0d4a50',svg:`<defs>${grad(id+'s',[[0,'#fbe7c4'],[.5,'#e3efd6'],[1,'#b4ddd2']])}${grad(id+'w',[[0,'#a6d8cd'],[.35,'#61b0ae'],[1,'#1c6a74']])}${grad(id+'g',[[0,'#fff6d6',.95],[1,'#fff6d6',0]],1)}</defs>`+
  B(0,0,360,310,`url(#${id}s)`)+C(180,262,120,`url(#${id}g)`)+C(180,262,38,'#fffaea')+P('M0 282Q60 222 128 262T250 246T360 268V320H0Z','#a5cfc3')+P('M0 300Q80 250 150 288T290 272T360 292V330H0Z','#7fb9ae')+
  B(0,304,360,340,`url(#${id}w)`)+P('M150 306h60l26 60h-112z','#fff6d6','opacity=".28"')+g('rip',[[60,350,40],[276,372,52],[90,436,70],[262,470,64],[60,540,90],[300,566,80]].map(([x,y,w])=>L(`M${x-w/2} ${y}q${w/4} -4 ${w/2} 0t${w/2} 0`,'#e6fff6',1.6,'opacity=".4"')).join(''))+
  st.map((p,i)=>[p,i]).reverse().map(([p,i])=>`<g transform="translate(${p.x} ${p.y}) scale(${p.s})">${E(3,9,44,13,'#0e4c55','opacity=".45"')}${E(0,5,41,13.5,'#3d7478')}<g data-k="s${i}" opacity="0">${E(0,5,41,13.5,'#c9a982')}${E(0,0,41,12.5,'#fff3da')}${E(-9,-2,20,5,'#ffffff','opacity=".6"')}</g>${E(0,0,41,12.5,'#5b9191',`data-k="d${i}"`)}</g>`).join('')+
  g('bird',P('M-15 -10Q-10 -25 6 -25Q15 -25 17 -17L24 -14 17 -12Q12 2 -5 -1L-34 -5Z','#1d3f4a')+P('M16 -17Q12 0 -3 -2Q2 -13 16 -17Z','#ffffff')+P('M-12 -9Q-2 -19 7 -11Q-4 -4 -20 -4Z','#2f6470')+C(11,-19,1.7,'#fff')+L('M-1 -1V7M4 -1V7','#1d3f4a',1.6))+
  reed(14,1,1.12)+reed(350,-1,.86)+T(180,116,16.5,'하루도 빠짐없이','#0d4a50')+T(180,166,46,'21일 연속','#0d4a50',R,'middle','data-k="v"'),st}},
 frame(q,u,t,o){const Z=Math.min(20,DT.streak.n-1),x=span(u,.05,.74)*Z,i=Math.min(Z,Math.floor(x+1e-6)),f=x-i,n=Math.min(Z,i+1),a=o.st[i],b=o.st[n],k=cl(f*1.7),s=mix(a.s,b.s,k);
  o.st.forEach((_,j)=>{const on=j<=i||(j===n&&k>=1);q['s'+j].setAttribute('opacity',on?1:0);q['d'+j].setAttribute('opacity',on?0:1)});
  q.v.textContent=daysRow(dayAt(k>=1?n:i,Z));q.bird.setAttribute('transform',`translate(${mix(a.x,b.x,k)} ${mix(a.y,b.y,k)-Math.sin(k*Math.PI)*34*s-5*s}) scale(${(b.x<a.x?-1:1)*Math.max(.42,s)*1.15} ${Math.max(.42,s)*1.15})`);
  q.rip.setAttribute('transform',`translate(${Math.sin(t*.8)*7} 0)`)}},

{k:'bottle',mood:1,name:'오랜만에 다시 들은 곡',make:id=>({ink:'#5a2740',svg:`<defs>${grad(id+'s',[[0,'#f0a08f'],[.6,'#fbd0a8'],[1,'#ffe9c4']])}${grad(id+'w',[[0,'#ffd7ad'],[.12,'#7dbfc2'],[1,'#1f7f95']])}${grad(id+'d',[[0,'#eccb95'],[1,'#d79f66']])}${grad(id+'b',[[0,'#d9f3e3',.9],[.5,'#6fb7a0',.62],[1,'#2d7f74',.82]])}</defs>`+
  B(0,0,360,300,`url(#${id}s)`)+C(248,292,52,'#fff3cf')+P('M0 292Q30 262 66 272T120 292Z','#b9727a')+P('M300 292Q330 270 360 276V292Z','#c98683')+
  B(0,290,360,200,`url(#${id}w)`)+g('gl',[[248,302,70],[240,314,46],[256,328,60],[244,344,34]].map(([x,y,w])=>B(x-w/2,y,w,3,'#fff3cf',1.5,'opacity=".75"')).join(''))+g('sw',[330,356,384].map((y,i)=>L(`M-40 ${y}`+'q18 -6 36 0t36 0'.repeat(7),'#d6f2ea',1.8,`opacity="${.35+i*.1}"`)).join(''))+
  g('sea',P('','',`data-k="wet"`).replace('fill=""','fill="#b98556"')+P('','',`data-k="sand"`).replace('fill=""',`fill="url(#${id}d)"`)+L('','#ffffff',9,'data-k="foam"')+L('','#e9fbf5',3,'data-k="foam2" opacity=".7"'))+
  g('',Array.from({length:26},(_,i)=>C((i*83)%360,520+(i*47)%112,1+(i%3)*.5,i%2?'#b98556':'#fbe3b8')).join('')+P('M52 594q10 -20 22 -22 12 4 20 24 -20 10 -42 -2z','#fff1df')+L('M74 573v22M66 578l5 18M82 579l-3 17','#d99b86',1.6)+P('M302 610l6 -14 6 14 15 1 -12 9 5 14 -14 -8 -13 8 4 -14 -12 -9z','#e8714e'))+
  g('sh',E(6,38,92,11,'#8a5236','opacity=".42"'))+
  g('bot',P('M-46 -14L-34 -17 38 -12 44 0 38 14 -36 18 -46 12Z','#fff2d8')+E(41,1,6.5,13,'#e9cfa3')+L('M41 -5q5 5 0 11q-4 -4 0 -7','#a9763f',1.6)+B(-8,-16,8,32,'#e2583e')+T(17,8,20,'♪','#5a2740')+
   P('M-82 -26Q-94 -26 -94 -12V13Q-94 27 -82 27H38Q60 27 68 12L104 11V-10L68 -11Q60 -26 38 -26Z',`url(#${id}b)`,'stroke="#eafff4" stroke-opacity=".75" stroke-width="2"')+B(100,-13,8,27,'#9ad0bb',3)+B(107,-9,20,19,'#b9814c',4)+B(111,-9,3,19,'#94623a')+L('M-78 -16Q-20 -20 34 -17','#ffffff',5,'opacity=".8"')+L('M-80 16H-30','#ffffff',2.5,'opacity=".45"'))+
  g('front',L('','#ffffff',6,'data-k="lap" opacity=".9"'))+
  T(180,112,16.5,'오랜만에 다시 들은 곡','#5a2740')+T(180,162,46,'121일 만에','#5a2740',R,'middle','data-k="v"')+g('song',T(180,197,17,'종이비행기 · 해질녘','#5a2740'))}),
 frame(q,u,t){const w=(y,a,p)=>{let d='';for(let x=-10;x<=370;x+=10)d+=(d?'L':'M')+x+' '+(y+Math.sin(x/46+p)*a+Math.sin(x/19-p*1.3)*a*.3).toFixed(1);return d},s=Math.sin(t*1.1)*11,e=w(452+s,8,t*.35);
  q.wet.setAttribute('d',w(446+11,9,t*.12)+'V960H-10Z');q.sand.setAttribute('d',w(470+Math.max(0,s)*.6,8,t*.35)+'V960H-10Z');q.foam.setAttribute('d',e);q.foam2.setAttribute('d',w(438+s*.8,7,t*.35+.7));
  const k=ease(span(u,.05,.6)),a=mix(-30,0,k);q.bot.setAttribute('transform',`translate(${mix(78,186,k)} ${mix(338,506,k)+Math.sin(t*1.7)*5*(1-k)}) scale(${mix(.3,1.12,k)}) rotate(${mix(-8,-14,k)+Math.sin(t*1.7)*6*(1-k)})`);
  q.sh.setAttribute('transform',`translate(${mix(78,186,k)} ${mix(338,506,k)}) scale(${mix(.3,1.12,k)}) rotate(-12)`);q.sh.setAttribute('opacity',span(k,.8,1));q.lap.setAttribute('d',w(452+s,8,t*.35));q.front.setAttribute('opacity',1-span(k,.5,.75));
  q.v.textContent=afterDays(Math.round(DT.again.days*ease(span(u,.05,.62))));q.song.setAttribute('opacity',span(u,.6,.7));q.sw.setAttribute('transform',`translate(${(t*7)%72-36} 0)`);q.gl.setAttribute('transform',`translate(${Math.sin(t)*3} 0)`)}},

{k:'repeat',mood:0,name:'멈추지 못한 곡',
 make:doodle('#ffe9df',id=>{
  const a=(d,R)=>[(180+R*Math.cos(d*Math.PI/180)).toFixed(1),(214+R*Math.sin(d*Math.PI/180)).toFixed(1)];
  const ring=()=>{const [x1,y1]=a(-40,98),[x2,y2]=a(255,98),[x3,y3]=a(255,62),[x4,y4]=a(-40,62),h=[a(250,122),a(294,82),a(250,38)];
    return`M${x1} ${y1}A98 98 0 1 1 ${x2} ${y2}L${h[0]}L${h[1]}L${h[2]}L${x3} ${y3}A62 62 0 1 0 ${x4} ${y4}Z`};
  return boil((s,f)=>
    `<g class="spin">${f(ring(),'#fe582e',3.4)}${s('M262 262Q240 296 204 300M103 178Q112 148 138 134',2.2)}</g>`+
    s('M150 206a9 9 0 1 1 9 9a5 5 0 1 1 4 -9M201 206a9 9 0 1 1 9 9a5 5 0 1 1 4 -9',2.6)+s('M158 239q8 -9 15 0t15 0t14 0',3)+
    s('M46 128Q28 152 24 184M62 146Q48 164 46 188M318 256Q314 288 294 308M336 262Q334 300 312 324',2.6)+
    f('M286 112q-13 18 0 25q14 -5 0 -25','#ffffff',2.4)+f('M312 136q-9 13 0 18q10 -4 0 -18','#ffffff',2.2)+f('M66 96q-10 14 0 20q11 -5 0 -20','#ffffff',2.2)+
    s('M150 322Q138 340 150 352L132 354M212 321Q232 334 226 352L246 354',3.6)+s('M92 366Q180 360 270 367M118 374Q170 370 214 374',2))},
  '다음 곡은','휴가 갔어요.','기다리다 지쳤대요.','멈추지 못한 곡','푸른 오후','여름잠 · 쉬지 않고 9번 연속 재생'),
 frame(q,u,t,o,el){doodleFrame(q,u,t);const s=u*1900-Math.max(0,u-.5)*1500;el.querySelectorAll('.spin').forEach(e=>e.setAttribute('transform',`rotate(${s.toFixed(1)} 180 214)`))}},

{k:'bed',mood:1,name:'가장 많이 들은 하루',
 make:doodle('#f6f3e9',id=>boil((s,f)=>
    s('M0 262Q30 236 52 258T84 286M276 288Q300 312 322 290T360 296',2.6)+
    f('M100 214Q96 118 142 108H218Q264 118 260 214Z','#f6f3e9')+s('M116 206Q114 134 150 124H212Q246 132 244 206',2)+
    f('M116 222Q108 176 142 172Q176 176 168 222Z','#f6f3e9')+f('M192 222Q184 176 218 172Q252 176 244 222Z','#f6f3e9')+
    s('M126 200q6 6 12 0M146 200q6 6 12 0M202 200q6 6 12 0M222 200q6 6 12 0',2.8)+s('M138 211q4 4 8 0',2.4)+C(218,212,3,K)+
    f('M114 188Q118 150 152 146Q184 138 188 164Q170 156 166 184Q140 174 114 188Z','#f6f3e9')+f('M181 166a7 7 0 1 1 13 4a7 7 0 0 1 -13 -4Z','#f6f3e9',2.4)+s('M126 178Q134 158 150 150M148 176Q152 160 166 153',1.8)+
    f('M84 232Q180 212 276 232V292Q276 334 234 334H126Q84 334 84 292Z','#f6f3e9',3.2)+s('M84 246Q104 262 124 246T164 246T204 246T244 246T276 244',2.4)+
    s('M112 278q8 -8 16 0t16 0M196 300q8 -8 16 0t16 0M148 312q8 -8 16 0M222 270q8 -8 16 0',1.9)+s('M104 346Q180 340 258 346',2)+C(180,322,2.6,K))+
    g('z1',T(0,0,26,'Z',K,H))+g('z2',T(0,0,26,'Z',K,H))+g('z3',T(0,0,26,'Z',K,H)),
  '이어폰이 먼저','잠들었어요.','사람은 아직 멀쩡했고요.','가장 많이 들은 하루','12월 17일','수요일, 3시간 47분 동안 들었어요.'),
 frame(q,u,t){doodleFrame(q,u,t);[1,2,3].forEach(i=>{const p=(t/3.6+i/3)%1;q['z'+i].setAttribute('transform',`translate(${258+p*52+Math.sin(p*7)*6} ${166-p*82}) rotate(${-12+p*24}) scale(${.4+p*.9})`);q['z'+i].setAttribute('opacity',Math.sin(p*Math.PI))})}},

{k:'plane',mood:0,name:'음악으로 다녀온 나라',make:id=>{
  const cloud=(x,y,s,c)=>`<g transform="translate(${x} ${y}) scale(${s})">${P('M-60 20Q-78 18 -72 2Q-66 -12 -48 -8Q-42 -34 -14 -30Q2 -50 26 -34Q50 -36 52 -12Q76 -12 74 8Q72 20 58 20Z',c)}</g>`;
  const oval='M180 88C262 88 294 134 294 232S262 376 180 376S66 330 66 232S98 88 180 88Z';
  const layer=(n,y,s,c,xs)=>g(n,[0,420].map(o=>xs.map(x=>cloud(x+o,y+(x%37)-18,s*(.8+(x%5)/10),c)).join('')).join(''));
  return{ink:'#4d1830',svg:`<defs>${grad(id+'w',[[0,'#ff9d86'],[1,'#ffc9a6']])}${grad(id+'s',[[0,'#1b4f9c'],[.5,'#5fb4dc'],[.8,'#ffd9b8'],[1,'#ffb59a']])}<clipPath id="${id}c"><path d="${oval}"/></clipPath></defs>`+
  B(0,0,360,640,`url(#${id}w)`)+P('M-6 400Q180 386 366 400V404Q180 390 -6 404Z','#e97b68')+L('M-20 90C18 120 24 330 -20 372M380 90C342 120 336 330 380 372','#e97b68',3)+
  `<g transform="translate(180 232) scale(1.19 1.15) translate(-180 -232)">${P(oval,'#e07f6e','transform="translate(5 7)"')}${P(oval,'#fff1e4')}</g><g transform="translate(180 232) scale(1.07 1.06) translate(-180 -232)">${P(oval,'#d9a897')}</g>`+
  `<g clip-path="url(#${id}c)">${B(50,80,260,310,`url(#${id}s)`)}${C(120,300,30,'#fff3d0')}${layer('c1',318,.62,'#ffe3cf',[20,130,250,370])}${layer('c2',346,.95,'#fff6ec',[60,220,390])}`+
  g('wing',P('M330 330L176 262 162 262 176 274 300 372H340Z','#f4f6fb')+P('M330 350L176 274 300 380H340Z','#9fb2cf')+P('M176 262L158 226 148 226 162 264Z','#e2413a')+P('M158 226L148 226 150 232 160 232Z','#fff')+L('M206 280L310 336','#c4d0e2',2)+P('M226 284l30 12 -4 9 -26 -13z','#dbe3ef'))+layer('c3',382,1.2,'#ffffff',[-10,170,330])+`</g>`+
  P('M74 200C78 128 116 98 180 98C116 108 88 138 84 200Z','#ffffff','opacity=".35"')+
  T(180,454,16.5,'음악으로 다녀온 나라','#4d1830')+T(180,506,48,'4개국','#4d1830',R,'middle','data-k="v"')+LANDS.map((n,i)=>g('p'+i,B(-37,-17,74,30,i%2?'#1b4f9c':'#e2413a',5)+T(0,4,15,n,'#fff'))).join('')}},
 frame(q,u,t){const N=LANDS.length,n=[.12,.27,.42,.57].slice(0,N).filter(x=>u>=x).length;q.v.textContent=countries(n>=N?DT.world.n:Math.max(1,n));[['c1',9],['c2',20],['c3',44]].forEach(([k,v])=>q[k].setAttribute('transform',`translate(${-(t*v%420)} 0)`));
  q.wing.setAttribute('transform',`translate(0 ${Math.sin(t*1.2)*2.4})`);LANDS.forEach((_,i)=>{const k=span(u,.12+i*.15,.17+i*.15),s=mix(1.7,1,ease(k));q['p'+i].setAttribute('transform',`translate(${180+(i-(N-1)/2)*82} 552) rotate(${[-4,3,-2,4][i]}) scale(${s})`);q['p'+i].setAttribute('opacity',k)})}},

{k:'album',mood:0,name:'가장 오래 들은 앨범',make:id=>{
  const r=rng(41);let sp='';for(let x=12;x<350;){const w=6+r()*9,h=176+r()*16;const c=['#1f5c63','#e2583e','#f7ead0','#2b2a4c','#c8432b','#7fb7a6','#5a2740','#ffd98a'][Math.floor(r()*8)];sp+=B(x,398-h,w,h,c,1)+B(x+w*.3,398-h+16+r()*20,w*.4,26+r()*40,'#ffffff66',1)+B(x+w-1.4,398-h,1.4,h,'#0003');x+=w+.8}
  return{ink:'#4a1f12',svg:`<defs>${grad(id+'a',[[0,'#1c7c8c'],[.62,'#8fd0c0'],[.63,'#f9d9a0'],[1,'#f3b36a']])}<clipPath id="${id}c"><rect x="-101" y="-101" width="202" height="202" rx="2"/></clipPath></defs>`+
  B(0,0,360,640,'#f5b83d')+C(180,250,210,'#f9c95c')+B(0,398,360,250,'#e9a227')+sp+B(-4,398,368,18,'#7a3b1e')+B(-4,398,368,5,'#a4552d')+P('M0 416H360L346 436H14Z','#c9851b')+
  g('disc',`<g data-k="spin">${C(0,0,95,'#17151c')}${[86,76,66,56,46].map(x=>`<circle r="${x}" fill="none" stroke="#3b3744" stroke-width="1.2"/>`).join('')}${P('M0 0L-30 -90A95 95 0 0 1 24 -92Z','#ffffff18')}${P('M0 0L30 90A95 95 0 0 1 -24 92Z','#ffffff18')}${C(0,0,32,'#e2583e')}${C(0,0,32,'none','stroke="#fff3" stroke-width="6"')}${B(-14,-20,28,5,'#fff3da',2)}${C(0,0,4.5,'#f5b83d')}</g>`)+
  g('slv',B(-96,-94,204,204,'#0003',3)+`<g clip-path="url(#${id}c)">${B(-101,-101,202,202,`url(#${id}a)`)}${C(38,14,44,'#ffe6a8')}${P('M-101 26Q-60 14 -20 28T60 24T101 30V60H-101Z','#1f97a0')}${P('M-101 44Q-50 32 0 46T101 42V64H-101Z','#e9fbf0')}${P('M-101 52Q-50 40 0 54T101 50V101H-101Z','#f6c884')}${L('M-46 78L-22 -34','#fff8e9',4)}${P('M-84 -8Q-68 -58 -16 -54Q26 -36 24 10Q8 -2 -4 5Q-16 -8 -34 -3Q-50 -16 -84 -8Z','#e2413a')}${P('M-16 -54Q-46 -46 -58 -11Q-44 -11 -34 -3Q-34 -36 -16 -54ZM-16 -54Q4 -34 -4 5Q8 -2 24 10Q26 -36 -16 -54Z','#fff3da')}${E(-34,84,34,5,'#b97b3f','opacity=".5"')}</g>`+P('M-101 -101H101L-101 60Z','#ffffff14')+B(-101,-101,202,202,'none',2,'stroke="#fff6" stroke-width="1.4"'))+
  T(180,480,16.5,'가장 오래 들은 앨범','#4a1f12')+g('txt',T(180,529,42,'여름의 끝','#4a1f12',R)+T(180,566,17,'여름잠 · 9시간 24분','#4a1f12'))}},
 frame(q,u,t){const k=ease(span(u,.06,.32)),d=ease(span(u,.34,.56));q.slv.setAttribute('transform',`translate(${180-26*d} ${mix(330,292,k)}) scale(${mix(.86,1,k)}) rotate(${-3*k})`);
  q.disc.setAttribute('transform',`translate(${180-26*d+96*d} ${mix(330,288,k)}) scale(${mix(.8,.98,k)})`);q.disc.setAttribute('opacity',k);q.spin.setAttribute('transform',`rotate(${(t*70)%360})`);q.txt.setAttribute('opacity',span(u,.36,.48));q.txt.setAttribute('transform',`translate(0 ${14*(1-ease(span(u,.36,.5)))})`)}}
];

/** Up to 21 steps are drawn one by one; a longer run counts faster over the same steps. */
const dayAt=(i,Z)=>Z<20?i+1:Math.round(1+(DT.streak.n-1)*i/20);
let made=0;
