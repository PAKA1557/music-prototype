// Plays the story's drawn cards inside the app. The app (RecapWeb.java) says which card, when to hold and where a finger is;
// the header, the progress and the order of the pages stay with the app.
const LEN=6;
/** Room for the listener's words where the paper, the sign or a neighbour leaves less (or more) than the design's own word took: card + drawing(+season). */
const ROOM={fl01:{'새벽 산책':172,'오후의 눈':300},fl02:{'새벽 산책':172,'오후의 눈':185},fl03:{'새벽 산책':132,'소요':128,'오후의 눈':190},fl13:{'새벽':150,'산책':140,'오후의 눈':195,'유월':190},fl12:{'새벽 산책':160,'소요':150,'오후의 눈':160,'유월':150},fl2:{'새벽 산책':122,'오후의 눈':102},
 again10:{'종이비행기':142,'해질녘':140,'121일 만에':170},again13:{'오랜만에 다시 들은 곡':122,'121일':118,'종이비행기':118,'해질녘':118},again2:{'빌린 날':104,'돌려준 날':104,'종이비행기':160,'해질녘':74},song10:{'푸른 오후':186,'152회':112,'여름잠':110},song13:{'푸른':104,'오후':104,'새벽 산책':196,'낮은 파도':196,'오후의 눈':196,'너머':196},song2:{'여름잠':270},
 artist10:{'여름잠':244},album10:{'여름의 끝':196,'여름잠 · 9시간 24분':196},album11:{'봄의 안부':212},album12:{'여름의 끝':216},album2:{'여름의 끝':262,'여름잠':262},found2:{'모래':172,'처음 만난 아티스트':172},rivals0:{'여름잠':150,'소요':150},
 repeat2:{'다음 리븐델':170},repeat11:{'푸른 오후':168},repeat13:{'푸른 오후':186,'여름잠':165},world0:{'대한민국':64,'일본':64,'영국':64,'브라질':64},world10:{'대한민국':78,'일본':78,'영국':78,'브라질':78},world12:{'대한민국':146,'일본':146,'영국':146,'브라질':146},world2:{'음악으로 다녀온 나라':180},
 bands2:{'2026년 장르 변천사':210,'결제':110,'기간 / 장르':130},day0:{'3월':120,'9월':136,'6월':120},day2:{'수요일':84},again12:{'오랜만이야.':180},hour2:{'푸른 오후':96,'또 밤 11시네요.':196,'지금':40},streak10:{'21':138},streak11:{'21':196},streak13:{'21':330,'일 연속':122},streak2:{'매일 듣기 쿠폰':210,'하루도 빠짐없이':112,'일 연속':104},streak21:{'일 연속':160,'하루도 빠짐없이':200},artist2:{'가을일보':176,'이번 순위':80},day13:{'푸른 오후':150,'오후의 눈':150},climb2:{'소음':80,'금지':80,'낮은 파도':146,'은파':146}};
/** How much of a taller screen lies above and below the drawing's own 360×640. */
let UP=0,DOWN=0;
const measure=()=>{const w=innerWidth,h=innerHeight,H=360*h/w,e=Math.max(0,H-640),top=(window.SAFE||0)*360/w;UP=Math.min(e,Math.max(e*.42,Math.min(top,e)));DOWN=e-UP};
/** Grounds and skies reach the edges of a taller screen: whatever touches the drawing's top or bottom edge goes on beyond it. */
function bleed(svg){if(UP+DOWN<1)return;const back=svg.getScreenCTM().inverse(),top=-UP-2,low=642+DOWN;
 svg.querySelectorAll('rect,image,path').forEach(e=>{if(e.closest('defs,clipPath,mask,pattern'))return;const b=e.getBBox(),m=back.multiply(e.getScreenCTM());if(Math.abs(m.b)>.001||Math.abs(m.c)>.001||m.a<.5||m.d<.5)return;
  const x0=b.x*m.a+m.e,x1=(b.x+b.width)*m.a+m.e,y0=b.y*m.d+m.f,y1=(b.y+b.height)*m.d+m.f,wide=x0<=3&&x1>=357||x1-x0>=355&&x0<72&&x1>288,all=y0<=1&&y1>=638;
  if(!wide&&!all&&e.tagName==='path'&&y1>=636&&x1-x0>150&&y1-y0>40&&!e.hasAttribute('transform')&&!e.dataset.k&&!e.dataset.m&&(e.hasAttribute('opacity')||/^url/.test(e.getAttribute('fill')))){const k=(low-y0)/(y1-y0);e.setAttribute('transform',`translate(0 ${(b.y*(1-k)).toFixed(1)}) scale(1 ${k.toFixed(3)})`);return} // a beam of light on the floor
  if(!wide&&!all)return;const up=wide&&y0<=1||all,down=wide&&y1>=638||all;if(!up&&!down)return;
  if(e.tagName!=='path'){const t=up?Math.min(b.y,(top-60-m.f)/m.d):b.y,l=down?Math.max(b.y+b.height,(low+60-m.f)/m.d):b.y+b.height;if(e.tagName==='image'&&e.getAttribute('width')<360)return;e.setAttribute('y',t);e.setAttribute('height',l-t);return}
  let d=e.getAttribute('d');if(down){const v=Math.round(b.y+b.height),to=((low+60-m.f)/m.d).toFixed(1);d=d.replace(new RegExp(`V${v}(?![\\d.])`,'g'),'V'+to).replace(new RegExp(`([ ,])${v}(?=H|Z)`,'g'),'$1'+to)}
  if(up&&/^M-?\d+ -?\d+H/.test(d)&&wide){const r=document.createElementNS('http://www.w3.org/2000/svg','rect');for(const[k,v]of Object.entries({x:b.x,y:(top-60-m.f)/m.d,width:b.width,height:b.y+1-(top-60-m.f)/m.d,fill:e.getAttribute('fill')}))r.setAttribute(k,v);e.before(r)}
  e.setAttribute('d',d)})}
const pen=document.createElement('canvas').getContext('2d');
/** Makes a line fit: smaller first, then cut short with an ellipsis. */
function fitOne(e,room){const s=e._s||(e._s=parseFloat(e.getAttribute('font-size')));e.setAttribute('font-size',s);let w=e.getComputedTextLength();if(!w||w<=room)return;const low=Math.max(Math.min(s,room<60?8:room<70?10:11.5),s*(s>70?.3:s>40?.42:.62)),z=Math.max(low,s*room/w);e.setAttribute('font-size',z.toFixed(2));if(e.children.length)return;let t=[...e.textContent];while(t.length>1&&e.getComputedTextLength()>room+.5){t.pop();e.textContent=t.join('').trimEnd()+'…'}}
/** A line set to one exact width: a short one is drawn larger instead of being pulled apart. */
function snug(e){const s=parseFloat(e.getAttribute('font-size')),w=+e.getAttribute('textLength'),c=getComputedStyle(e);pen.font=`${c.fontWeight} ${s}px ${c.fontFamily}`;const r=w/Math.max(1,pen.measureText(e.textContent).width);if(r>1.2){e.setAttribute('font-size',(s*Math.min(s>30?1.12:1,r)).toFixed(1));e.removeAttribute('textLength');e.removeAttribute('lengthAdjust')}else if(r<.75)e.setAttribute('font-size',(s*Math.max(.7,r/.8)).toFixed(1))}
function fit(svg,card){const at={...ROOM[card.k+(card.look||0)],...ROOM[card.k+(card.look||0)+card.s]};svg.querySelectorAll('[data-w],[data-r]').forEach(e=>{const k=e.dataset.w,fixed=+e.dataset.r||at[k];let room=fixed;
 if(!room){let turned=false;for(let p=e;p&&p!==svg;p=p.parentNode)if(p.hasAttribute('transform')||p.dataset.m&&!/^(rise|fade|off|show|late)/.test(p.dataset.m))turned=true;const s=parseFloat(e.getAttribute('font-size')),c=getComputedStyle(e);pen.font=`${c.fontWeight} ${s}px ${c.fontFamily}`;const own=pen.measureText(k).width*1.12,x=parseFloat(e.getAttribute('x'))||0,a=e.getAttribute('text-anchor');
  room=turned?own:Math.max(own,a==='middle'?2*Math.min(x-22,338-x):a==='end'?x-22:338-x)}
 if(e.hasAttribute('textLength'))snug(e);else fitOne(e,room)});
 // the colour that runs through the sung title is as wide as the title
 svg.querySelectorAll('[data-sweep]').forEach(r=>{const t=[...svg.querySelectorAll('[data-w]')].find(e=>e.dataset.w===r.dataset.sweep);if(t){const w=t.getComputedTextLength()+14;r.setAttribute('x',180-w/2);r.setAttribute('width',w);r.dataset.m=r.dataset.m.replace(/,[\d.]+$/,','+(180-w/2).toFixed(1))}})}

const made2=new Map();let cur=null,run=false,lastT=0;
const app=(f,...a)=>{if(window.App&&App[f])App[f](...a)};
let boxW=0,boxH=0;
/** The page may be made before it has a size, and a folding phone changes it: the drawings are made again for the new one. */
function sized(){if(innerWidth===boxW&&innerHeight===boxH)return;boxW=innerWidth;boxH=innerHeight;measure();for(const[j,w]of made2)if(w!==cur){w.el.remove();made2.delete(j)}
 if(cur&&made2.has(cur.i)){const old=cur;made2.delete(old.i);const v=build(old.i);for(const k of['at','u','st','done','over','used'])v[k]=old[k];cur=v;draw1(v,0);if(old.el.classList.contains('on'))v.el.classList.add('on');old.el.remove()}}
addEventListener('resize',()=>{if(innerWidth>0&&window.LIVE)sized()});
function build(i){if(made2.has(i))return made2.get(i);const p=PLAY[i],card=cardOf(p.s,p.k,p.look,p.seed),el=document.createElement('div');el.className='card';document.body.append(el);const show=put2(el,card),v={i,card,el,show,at:0,u:0,st:0,done:0,over:false};draw1(v,0);made2.set(i,v);return v}
const draw1=(v,d)=>{const c=v.card,q=v.show.q;v.at+=d;
 if(c.play){const to=v.st<c.play.length?c.play[v.st]:1;v.u=Math.min(to,v.u+d/LEN);v.show(v.u,v.at);const w=v.u>=to;q.h1.setAttribute('display',w&&v.st===0?'inline':'none');q.h2.setAttribute('display',w&&v.st>0&&v.st<c.play.length?'inline':'none');return v.u}
 if(c.wait){const u=v.done?Math.min(1,(v.at-v.done)/2.6):0;v.show(u,v.at);return u}
 const u=Math.min(1,v.at/LEN/(c.long||1));v.show(u,v.at);return u};
/** Shows card i from its start; the next one is drawn ahead while this one plays. */
window.go=(i,next)=>{try{start(i,next)}catch(e){console.error(e.stack||e);const v=made2.get(i);if(v){v.el.remove();made2.delete(i)}cur=null;app('failed',i)}};
const pictures=v=>Promise.race([Promise.all([...v.el.querySelectorAll('image')].map(e=>{const p=new Image();p.src=e.getAttribute('href');return p.decode().catch(()=>0)})),new Promise(r=>setTimeout(r,1500))]);
/** Every line on the card once, for a screen reader. */
const spoken=v=>[...new Set([...v.el.querySelectorAll('text')].map(e=>e.textContent.trim()).filter(Boolean))].join(', ');
const start=(i,next)=>{sized();const old=cur;if(made2.has(i)&&made2.get(i).card.wait&&made2.get(i).used){made2.get(i).el.remove();made2.delete(i)}
 const v=build(i);v.at=v.u=v.st=v.done=0;v.over=false;v.used=true;draw1(v,0);cur=v;run=false;
 pictures(v).then(()=>{if(cur!==v&&cur?.i!==i)return;const w=cur;for(const x of made2.values())x.el.style.zIndex=x===w?2:1;w.el.classList.add('on');run=true;app('ready',i,w.show.o.ink||'#ffffff',w.card.play||w.card.wait?0:LEN*(w.card.long||1),spoken(w));
  setTimeout(()=>{if(cur!==w)return;for(const[j,z]of made2)if(z!==w&&j!==next){z.el.remove();made2.delete(j)}},420);
  if(next>=0)setTimeout(()=>{if(cur===w)ahead(next)},900)})};
/** Gets a card ready while something else is on. */
window.ahead=i=>{try{sized();build(i)}catch(e){console.error(e.stack||e)}};
window.hold=()=>{run=false};window.resume=()=>{run=true};
/** The app is on one of its own pages. */
window.away=()=>{const v=cur;cur=null;if(v)setTimeout(()=>{if(cur!==v){v.el.remove();made2.delete(v.i)}},420)};
window.seek=(i,u)=>{sized();const v=build(i);cur=v;v.el.classList.add('on');v.el.style.transition='none';run=false;const c=v.card;if(c.play){v.st=c.play.length;v.u=u;v.at=u*LEN;v.show(u,v.at)}else{v.at=u*LEN*(c.long||1);v.show(u,v.at)}};
const point=(x,y)=>document.elementsFromPoint(x,y).map(e=>e.closest&&e.closest('[data-act],[data-pick]')).find(Boolean);
const act=n=>{const v=cur,p=v&&v.card.play;if(!p||v.st>=p.length||(n===1)!==(v.st===0)||(v.st===1&&v.u<p[1]))return false;v.st++;return true};
let pull=null;
/** A finger on an interactive card. Answers whether the card used it. */
window.touch=(kind,x,y)=>{const v=cur;if(!v)return false;const c=v.card;
 if(kind===0){const a=point(x,y);pull=a&&a.dataset.act==='2'?{x,far:x,dir:0,n:0,moved:false}:null;return !!a}
 if(kind===1){if(!pull||!c.play||v.st>=c.play.length)return false;const k=360/innerWidth,dx=(x-pull.x)*k,m=(x-pull.far)*k;if(Math.abs(dx)>8)pull.moved=true;if(pull.moved)v.show.q.cap.setAttribute('transform',`translate(${Math.max(-60,Math.min(60,dx*.7))} 0) rotate(${Math.max(-16,Math.min(16,dx*.16))} 180 340)`);
  if(Math.abs(m)>26){const d=Math.sign(m);if(pull.dir&&d!==pull.dir&&++pull.n%2===0)act(2);pull.dir=d;pull.far=x}else if(Math.sign(m)===pull.dir)pull.far=x;return pull.moved}
 const was=pull;pull=null;if(v.show.q.cap)v.show.q.cap.removeAttribute('transform');if(was&&was.moved)return true;if(kind===3)return false;
 const h=point(x,y);if(!h)return false;if(h.dataset.act){if(c.play&&v.st<c.play.length&&(+h.dataset.act===1)===(v.st===0)){act(+h.dataset.act);return true}return false}
 if(h.dataset.pick!==undefined&&c.wait){if(!v.done){v.done=v.at||.01;c.tap(v.show.q,v.show.o,+h.dataset.pick)}return true}return false};
let told=0;
function tick(n){const d=Math.min(.1,(n-lastT)/1000);lastT=n;const v=cur;if(v&&run){const u=draw1(v,d);if(v.card.play||v.card.wait){if(n-told>90||u>=1&&!v.over){told=n;app('at',v.i,u)}if(u>=1&&!v.over){v.over=true;app('done',v.i)}}}requestAnimationFrame(tick)}
Promise.all(['300 20px "IBM Plex Sans KR"','400 20px "IBM Plex Sans KR"','700 20px "IBM Plex Sans KR"','20px "Nanum Pen Script"','700 20px "Nanum Gothic Coding"','20px "Black Han Sans"','800 20px "Nanum Myeongjo"'].map(f=>document.fonts.load(f,'가A1'))).catch(()=>0).then(()=>{requestAnimationFrame(tick);sized();window.LIVE=true;app('loaded')});
