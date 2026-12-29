// What each card says. The drawings name the words of the design's made-up listener; here every one of those words is
// answered with what this listener really heard (window.DATA, written by RecapData.java), in the phone's language.
const DT=window.DATA,LA=DT.lang==='ko'?0:DT.lang==='ja'?2:1,pick3=(...a)=>a[LA];
const esc=s=>String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
const num=n=>Number(n).toLocaleString(['ko-KR','en-US','ja-JP'][LA]);
const EN=['January','February','March','April','May','June','July','August','September','October','November','December'];
const month=m=>pick3(m+'월',EN[m-1],m+'月'),date=(m,d)=>pick3(`${m}월 ${d}일`,`${EN[m-1].slice(0,3)} ${d}`,`${m}月${d}日`),two=n=>String(n).padStart(2,'0'),dot=(m,d)=>two(m)+'. '+two(d);
const when=x=>x?date(x.m,x.d):'',WD=[['월','화','수','목','금','토','일'],['Mon','Tue','Wed','Thu','Fri','Sat','Sun'],['月','火','水','木','金','土','日']][LA];
const weekday=w=>pick3(WD[w]+'요일',['Monday','Tuesday','Wednesday','Thursday','Friday','Saturday','Sunday'][w],WD[w]+'曜日');
const mins=ms=>Math.round(ms/6e4),minute=n=>pick3(num(n)+'분',num(n)+' min',num(n)+'分');
const dur=ms=>{const t=mins(ms),h=Math.floor(t/60),m=t%60;return h?pick3(`${h}시간${m?` ${m}분`:''}`,`${h} h${m?` ${m} min`:''}`,`${h}時間${m?`${m}分`:''}`):minute(t)};
/** Whole hours; under an hour the minutes. */
const hours=ms=>ms<36e5?dur(ms):pick3(Math.floor(ms/36e5)+'시간',Math.floor(ms/36e5)+' h',Math.floor(ms/36e5)+'時間');
const h12=h=>h%12||12,half=h=>pick3(h<12?'오전':'오후',h<12?'AM':'PM',h<12?'午前':'午後'),hour=h=>pick3(`${half(h)} ${h12(h)}시`,`${h12(h)} ${half(h)}`,`${half(h)}${h%12}時`);
/** The way people say it: 밤 11시, 새벽 2시. */
const hourSaid=h=>LA?hour(h):(h<1||h>=20?'밤':h<6?'새벽':h<12?'아침':h<18?'오후':'저녁')+` ${h12(h)}시`;
const clock=(h,m)=>pick3(`${h<1||h>=20?'밤':h<6?'새벽':h<12?'아침':h<18?'오후':'저녁'} ${h12(h)}시${m?` ${m}분`:''}`,`${h12(h)}:${two(m)} ${half(h)}`,`${half(h)}${h%12}時${m?m+'分':''}`);
const KO1=['','한','두','세','네','다섯','여섯','일곱','여덟','아홉'],KO10=['','열','스물','서른','마흔','쉰','예순','일흔','여든','아흔'],koNum=n=>n<1||n>99?String(n):n===20?'스무':KO10[Math.floor(n/10)]+KO1[n%10];
const times=n=>pick3(num(n)+'회',num(n)+(n===1?' play':' plays'),num(n)+'回'),place=n=>pick3(num(n)+'위','No. '+num(n),num(n)+'位'),daysN=n=>pick3(num(n)+'일',num(n)+(n===1?' day':' days'),num(n)+'日');
const batchim=w=>{const s=String(w).replace(/[^\p{L}\p{N}]+$/u,''),c=s.charCodeAt(s.length-1);return c>=0xAC00&&c<=0xD7A3?(c-0xAC00)%28:/[013678]$/.test(s)?1:/[bckmnpltr]$/i.test(s)&&s.length>1?1:0};
const josa=(w,a,b)=>w+(batchim(w)?a:b);
const dots=(...a)=>a.filter(Boolean).join(' · ');
/** A name shortened where a figure has to follow on the same line. Hangul counts as one, Latin letters as a little over half. */
const short=(t,n)=>{t=String(t||'');let w=0,i=0;const a=[...t];for(;i<a.length&&w<=n;i++)w+=a[i].charCodeAt(0)>0x2e80?1:.56;return w<=n?t:a.slice(0,i-2).join('').trimEnd()+'…'};
/** A title over two lines, broken at the space nearest its middle. */
const lines2=t=>{t=String(t);const m=t.length/2;let b=-1;for(let i=1;i<t.length-1;i++)if(t[i]===' '&&(b<0||Math.abs(i-m)<Math.abs(b-m)))b=i;return b<0?[t,'']:[t.slice(0,b),t.slice(b+1)]};
const SEASON=[['연말','봄','여름','가을'],['Year-end','Spring','Summer','Fall'],['年末','春','夏','秋']][LA],S4=[['겨울','봄','여름','가을'],['Winter','Spring','Summer','Fall'],['冬','春','夏','秋']][LA];
const SN=DT.year&&DT.s===0?pick3(DT.year+'년',''+DT.year,DT.year+'年'):SEASON[DT.s],THIS=DT.s===0?pick3('올해','this year','今年'):pick3('이번 '+SEASON[DT.s],'this '+SEASON[DT.s].toLowerCase(),'この'+SEASON[DT.s]);
const span2=(a,b,d)=>a===b?month(a):month(a)+(d||' – ')+month(b);
const joinTo=(a,b)=>pick3(`${a}에서 ${b}${batchim(b)&&batchim(b)!==8?'으로':'로'}`,`${a} to ${b}`,`${a}から${b}へ`);

/** The same words in every Recap, in the other two languages. */
const SAY={
 '음악과 보낸 시간':['Time with music','音楽と過ごした時間'],'첫 곡':['first song','最初の曲'],'마지막 곡':['last song','最後の曲'],
 '다음 곡은':['The next song',"次の曲は"],'휴가 갔어요.':['is on vacation.','休暇中です。'],'얼어붙었대요.':['froze solid.','凍りました。'],'꽃놀이 갔어요.':['went to see blossoms.','お花見中です。'],'녹아내렸어요.':['has melted.','溶けました。'],'낙엽에 묻혔어요.':['is under the leaves.','落ち葉の下です。'],
 '기다리다 지쳤대요.':['It got tired of waiting.','待ちくたびれたそうです。'],'아직도 차례를 기다려요.':['Still waiting for its turn.','まだ順番を待っています。'],'돌아올 생각이 없대요.':['It is not coming back.','帰る気はないそうです。'],'이 곡 앞이 제일 시원했대요.':['It was cooler in front of this one.','この曲の前が一番涼しかったそうです。'],'찾는 데 좀 걸린대요.':['Finding it takes a while.','見つけるのに少しかかるそうです。'],'멈추지 못한 곡':['The song on repeat','止められなかった曲'],
 '가장 오래 들은 시간대':['Your listening hour','一番聴いた時間帯'],'가장 오래 들은 시간':['Your listening hour','一番聴いた時間'],'이 시간에 음악이 가장 길었어요.':['Music lasted longest at this hour.','この時間が一番長い時間でした。'],
 '음악을 가장 오래 들은 날':['Your biggest music day','音楽を一番聴いた日'],'가장 많이 들은 하루':['Your biggest music day','一番聴いた一日'],'파도가 지우기 전에 적어 둔 날':['Written before the waves came','波が消す前に書いた日'],'오늘의 메뉴 말고, 그날':['Not a menu, just that day','メニューではなく、あの日'],'들은 시간':['Time','聴いた時間'],'그날의 1위':['No. 1 that day','その日の1位'],'하루 종일 음악':['MUSIC ALL DAY','一日中、音楽'],'맨 앞, 혼자':['Front row','最前列'],
 '하루도 빠짐없이':['Every single day','一日も欠かさず'],'매일 듣기 쿠폰':['Daily card','毎日リスニングカード'],'첫 장':['Card 1','1枚目'],
 '신분증은':['No need for','身分証は'],'넣어두세요.':['your ID card.','しまってください。'],'초를 세어 봤거든요.':['We counted the candles.','ろうそくを数えました。'],'새싹에게 물어봤거든요.':['We asked the sprout.','新芽に聞きました。'],'거북이에게 물어봤거든요.':['We asked the turtle.','亀に聞きました。'],'나이테를 세어 봤거든요.':['We counted the rings.','年輪を数えました。'],'나의 청취 나이':['My listening age','わたしの音楽年齢'],
 '오랜만에 다시 들은 곡':['Back after a long time','久しぶりに聴いた曲'],'가장 오랜만에 다시 들은 곡':['Back after the longest time','一番久しぶりに聴いた曲'],'오랜만이야.':['Long time no see.','久しぶり。'],'페이지':['page again','ページ'],'빌린 날':['Borrowed','貸出日'],'돌려준 날':['Returned','返却日'],'돌려주는 걸 잊을 만큼 오래 비워 뒀어요.':['Away long enough to forget returning it.','返すのを忘れるほど空いていました。'],'반납 연체':['OVERDUE','延滞'],
 '음악으로 다녀온 나라':['Countries through music','音楽で訪れた国'],'음악으로 지나온 역':['stops reached by music','音楽で通った駅'],'오래 머문 네 나라':['Top four stays','長くいた4か国'],'오래 머문 나라':['Longest stays','長くいた国'],'사증 VISAS':['VISAS','査証 VISAS'],
 '가장 오래 들은 아티스트':['Your top artist','一番聴いたアーティスト'],'이번 순위':['Ranking','今回の順位'],'가장 오래 들은 아티스트. 벤치에 두고 간 기타는 아직 따뜻하다.':['Your most played artist. The guitar left on the bench is still warm.','一番聴いたアーティスト。ベンチのギターはまだ温かい。'],
 '가장 오래 들은 앨범':['Your top album','一番聴いたアルバム'],
 '좀 늦게':['Took a while,','少し遅れて'],'꽂혔어요.':['then it hooked you.','ハマりました。'],'역주행한 곡':['The late climber','急上昇した曲'],'소음':['QUIET','静粛'],'금지':['PLEASE','願います'],'위':['','位'],
 '가장 많이 들은 곡':['Your top song','一番聴いた曲'],'올해 가장 많이 들은 곡':['Your top song of the year','今年一番聴いた曲'],'예약 1번':['Up next: 1','予約 1番'],'오늘의 점수':["Tonight's score",'今日の点数'],'만점':['Perfect','満点'],'이제 가사 안 봐도 부르겠어요.':['You could sing it without the lyrics.','もう歌詞を見なくても歌えそうです。'],
 '계절마다 가장 많이 들은 곡':['Your top song each season','季節ごとに一番聴いた曲'],'네 계절의 노래':['Songs of four seasons','四季の歌'],'올해의 음악 변천사':['How your music changed','今年の音楽の移り変わり'],'기간 / 장르':['Months / Genre','期間 / ジャンル'],'합계':['TOTAL','合計'],'결제':['Paid with','お支払い'],'두 귀, 일시불':['two ears, in full','両耳・一括'],'환불 불가. 이미 다 들으셨습니다.':['No refunds. You heard it all.','返金不可。もう全部聴きました。'],'그 외':['Other','その他'],
 '왜 이제야':['Where have you','なぜ今まで'],'나타났을까요.':['been all this time?','出会えなかったの？'],'선물처럼 도착했어요.':['It arrived like a gift.','贈り物のように届きました。'],'올해의 발견':['Discovery of the year','今年の発見'],'한 번에 한 명':['One at a time','一度に一人'],'0원':['FREE','0円'],'돌려 보세요':['Turn it','回してみて'],'흔들거나 톡톡 쳐 보세요':['Shake it or tap it','振るか、軽くたたいて'],'처음 만난 아티스트':['New to you','初めて出会ったアーティスト'],
 '가장 빠르게 빠져든 곡':['The song that hooked you fastest','一番早くハマった曲'],'회 재생':['plays','回再生'],'처음 듣고 24시간 동안':['within 24 hours of first hearing it','初めて聴いてから24時間で'],'올해의 라이벌':['Rivals of the year','今年のライバル'],
 '지금':['now','今'],'듣는 중':['Playing','再生中'],'여름이 녹는 동안':['While summer melted','夏が溶ける間に'],
 '2시 방향':['Exit right','2時の方向'],'네버랜드 방면':['toward Neverland','ネバーランド方面'],'다음 리븐델':['Then Rivendell','次はリヴェンデル'],'계속 회전':['Keep turning','そのまま周回'],'나갈 길 없음':['No way out','出口なし'],'계속 달리세요':['Keep driving','走り続けて'],'제자리입니다':['Same spot again','元の場所です'],'바퀴째':['laps','周目'],'도착 예정':['Arrival','到着予定'],'오후 6:20':['6:20 PM','午後6:20'],'없음':['Never','なし'],'붉은 여왕 광장':["Red Queen's Square",'赤の女王広場'],'호그스미드역':['Hogsmeade Station','ホグズミード駅'],'네버랜드':['Neverland','ネバーランド'],'리븐델':['Rivendell','リヴェンデル'],'샹그릴라':['Shangri-La','シャングリラ'],'마콘도':['Macondo','マコンド'],
 '올해의 아티스트 아홉':['Nine artists of the year','今年のアーティスト9組'],'잠깐, 넘기기 전에':['Wait, before you go on','めくる前に、ちょっと'],'맞혀 보세요.':['can you guess it?','当ててみて。'],'맞았어요!':['You got it!','正解です！'],'본인도 몰랐네요.':['Even you missed it.','自分でも知らなかったですね。'],'잠깐만요':['Hold on','ちょっと待って'],'빠뜨린 곡이 있어요.':['We left a song out.','忘れていた曲があります。'],'틀 때마다 넘긴 곡':['Skipped every time','毎回飛ばした曲'],'아직도 넘기는 중이에요.':['And it still comes up.','それでもまた流れてきます。'],'끝':['The end','おしまい'],'들어 줘서 고마워요.':['Thanks for listening.','聴いてくれてありがとう。'],'끝난 줄 알았죠?':['Thought it was over?','終わったと思った？'],'딱 한 번 듣고 다시는 안 들은 곡':['Heard once and never again','一度だけ聴いて、それきりの曲']};

const nm=x=>x?x.name:'',by=x=>x&&x.artist||'';
/** For each card: the design's word on the left, the listener's own on the right. */
const TABLE={
open:()=>{const n=mins(DT.ms),d=Math.round(n/1440);return{'9,385분':minute(n),'6월 – 8월':span2(DT.m0,DT.m1),'33,665':num(n),'8,026':num(n),
 '2026년, 한 해 동안 음악과 보낸 시간':pick3(DT.ongoing?`${DT.year}년, 지금까지 음악과 보낸 시간`:`${DT.year}년, 한 해 동안 음악과 보낸 시간`,`${DT.year}, your time with music`,`${DT.year}年、音楽と過ごした時間`),
 '분. 꼬박 23일이에요.':d>1?pick3(`분. 꼬박 ${d}일이에요.`,`minutes. That is ${d} whole days.`,`分。まる${d}日です。`):pick3(`분. ${Math.max(1,Math.round(n/60))}시간이에요.`,`minutes. That is ${Math.max(1,Math.round(n/60))} hours.`,`分。${Math.max(1,Math.round(n/60))}時間です。`),
 '9월부터 11월까지':pick3(DT.m0===DT.m1?month(DT.m0):`${month(DT.m0)}부터 ${month(DT.m1)}까지`,`${month(DT.m0)} to ${month(DT.m1)}`,`${month(DT.m0)}から${month(DT.m1)}まで`),'분 동안 음악과 함께했어요.':pick3('분 동안 음악과 함께했어요.','minutes with music.','分、音楽と一緒でした。')}},
fl:()=>{const a=DT.first,b=DT.last,A=when(a),Z=when(b),n=lines2(a.name),f=DT.whole?pick3(`${SN}의 첫 곡`,`First song of ${SN}`,`${SN}の最初の曲`):pick3('기록에 남은 첫 곡','First song on record','記録に残る最初の曲'),l=DT.ongoing?pick3('지금까지 마지막 곡','Latest song','今のところ最後の曲'):pick3(`${SN}의 마지막 곡`,`Last song of ${SN}`,`${SN}の最後の曲`);
 return{'@first':dots(f,A),'@last':dots(l,Z),'새벽 산책':a.name,'소요':by(a),'오후의 눈':b.name,'유월':by(b),'소요, 3월 1일':[by(a),A].filter(Boolean).join(', '),'유월, 5월 31일':[by(b),Z].filter(Boolean).join(', '),
 '6월 1일, 첫 곡':pick3(`${A}, 첫 곡`,`${A}, first song`,`${A}、最初の曲`),'9월 1일, 첫 곡':pick3(`${A}, 첫 곡`,`${A}, first song`,`${A}、最初の曲`),'8월 31일, 끝 곡':pick3(`${Z}, 끝 곡`,`${Z}, last song`,`${Z}、最後の曲`),'11월 30일, 마지막 곡':pick3(`${Z}, 마지막 곡`,`${Z}, last song`,`${Z}、最後の曲`),
 '새벽':n[0],'산책':n[1],'봄의 처음과 끝':pick3('봄의 처음과 끝','Where spring began and ended','春の始まりと終わり')}},
repeat:()=>{const r=DT.repeat,n=pick3(r.n+'번 연속',r.n+' in a row',r.n+'回連続');return{'푸른 오후':r.name,'여름잠':by(r),'여름잠 · 쉬지 않고 9번 연속 재생':dots(short(by(r),12),pick3(`쉬지 않고 ${r.n}번 연속 재생`,`${r.n} plays in a row`,`休まず${r.n}回連続再生`)),'쉬지 않고 9번 연속':pick3(`쉬지 않고 ${r.n}번 연속`,`${r.n} times without a break`,`休まず${r.n}回連続`),'9번 연속':n,'9번 연속, 멈추지 못한 곡':pick3(`${n}, 멈추지 못한 곡`,`${n}, no stopping it`,`${n}、止められなかった曲`),
 '푸른 오후 방면':pick3(`${short(r.name,9)} 방면`,`toward ${short(r.name,9)}`,`${short(r.name,9)}方面`),'푸른 오후, 쉬지 않고 9번 연속':pick3(`${short(r.name,12)}, 쉬지 않고 ${r.n}번 연속`,`${short(r.name,12)}, ${r.n} times in a row`,`${short(r.name,12)}、休まず${r.n}回連続`)}},
hour:()=>{const h=DT.hour.h,b=DT.hour.next||[],t=DT.top;return{'오후 11시':hour(h),'11':String(LA===2?h%12:h12(h)),'오후':half(h),'오후 열한 시':pick3(`${half(h)} ${koNum(h12(h))} 시`,`${h12(h)} ${half(h)}`,`${half(h)}${h%12}時`),'오전 8시':b[0]===undefined?'':hour(b[0]),'2위':b[0]===undefined?'':place(2),'오후 6시':b[1]===undefined?'':hour(b[1]),'3위':b[1]===undefined?'':place(3),
 '12월 31일 목요일':DT.end?`${date(DT.end.m,DT.end.d)} ${weekday(DT.end.w)}`:'','또 밤 11시네요.':pick3(`또 ${hourSaid(h)}네요.`,`${hour(h)} again.`,`また${hour(h)}ですね。`),'밤 11시에만 4,180분':pick3(`${hourSaid(h)}에만 ${minute(mins(DT.hour.ms))}`,`${minute(mins(DT.hour.ms))} at ${hour(h)} alone`,`${hour(h)}だけで${minute(mins(DT.hour.ms))}`),'푸른 오후':nm(t)}},
day:()=>{const x=DT.day,d=date(x.m,x.d),t=x.top||DT.top,p=dur(x.ms);return{'1월 17일':d,'3시간 47분':p,'17':String(x.d),'3월':month(x.m),'6월':month(x.m),'9월':month(x.m),'9월 17일':d,'6월 17일':d,'수요일':weekday(x.w),'가장 많이 들은 하루, 17일':pick3(`가장 많이 들은 하루, ${x.d}일`,`Your biggest day, the ${x.d}${[,'st','nd','rd'][x.d%10*(~~(x.d/10)!==1)]||'th'}`,`一番聴いた日、${x.d}日`),'푸른 오후':nm(t),'오후의 눈':nm(x.last),'0617 0347':two(x.m)+two(x.d)+' '+two(Math.floor(mins(x.ms)/60))+two(mins(x.ms)%60)}},
streak:()=>{const n=DT.streak.n;return{'21일 연속':daysRow(n),'21':String(n),'일 연속':pick3('일 연속','days in a row','日連続')}},
age:()=>{const a=DT.age,y=a.from===a.to?String(a.from):`${a.from}–${a.to}`;return{'27살':pick3(a.age+'살',String(a.age),a.age+'歳'),'2016–2018년 노래를 가장 오래 들었어요.':pick3(`${y}년 노래를 가장 오래 들었어요.`,`Mostly songs from ${y}.`,`${y}年の曲を一番長く聴きました。`),'2016–2018년 노래를 오래 들었어요.':pick3(`${y}년 노래를 오래 들었어요.`,`Mostly songs from ${y}.`,`${y}年の曲をよく聴きました。`)}},
again:()=>{const a=DT.again,n=a.days;return{'121일 만에':afterDays(n),'종이비행기 · 해질녘':dots(short(a.name,15),short(by(a),9)),'종이비행기':a.name,'해질녘':by(a),'121':String(n),'일 만에 돌아온':pick3('일 만에 돌아온','days later,','日ぶりに帰ってきた'),'121일':daysN(n),'만에 나를 다시 틀었네.':pick3('만에 나를 다시 틀었네.','and you played me again.','ぶりにまたかけてくれたね。'),'만에 펼친':pick3('만에 펼친','later, the','ぶりに開いた')}},
world:()=>{const n=DT.world.n,t=DT.world.list,o={'4개국':countries(n)};['대한민국','일본','영국','브라질'].forEach((k,i)=>o[k]=t[i]?t[i].name:'');o['한국']=t[0]?LA===0&&t[0].code==='KR'?'한국':t[0].name:'';
 o['대한민국 입국']=t[0]?pick3(t[0].name+' 입국','ARRIVED '+t[0].name,t[0].name+' 入国'):'';return o},
artist:()=>{const a=DT.artist,t=a.top,p=dur(a.ms),h=Math.floor(a.ms/36e5),no1=a.again?pick3(`${short(a.name,11)}, 또 1위`,`${short(a.name,11)}: No. 1 again`,`${short(a.name,11)}、また1位`):pick3(`${short(a.name,11)}, 1위`,`${short(a.name,11)}: No. 1`,`${short(a.name,11)}、1位`);
 return{'여름잠':a.name,'71시간 20분':p,'18시간 12분':p,'2026 여름 페스티벌':pick3(`${DT.year} 여름 페스티벌`,`SUMMER FESTIVAL ${DT.year}`,`${DT.year} サマーフェスティバル`),'소요 · 은파':dots(t[1],t[2]),'유월 · 해질녘 · 하루나기':dots(t[3],t[4],t[5]),'모래 · 종이배 · 새벽달 · 너머':dots(...t.slice(6,10)),
 '열여덟 시간':h<1?dur(a.ms):pick3(koNum(h)+' 시간',h+(h===1?' HOUR':' HOURS'),h+' 時間'),'가을일보':pick3('가을일보','FALL TIMES','秋の日報'),'제 91호':pick3(`제 ${DT.dayN}호`,`No. ${DT.dayN}`,`第${DT.dayN}号`),'11월 30일':date(DT.end.m,DT.end.d),'여름잠, 또 1위':no1,'가을 내내 18시간 12분 독주':pick3(`가을 내내 ${p} 독주`,`${p} in front, all fall long`,`秋の間ずっと${p}独走`),
 '1 여름잠':t[0]?'1 '+t[0]:'','2 소요':t[1]?'2 '+t[1]:'','3 은파':t[2]?'3 '+t[2]:'','4 유월':t[3]?'4 '+t[3]:''}},
album:()=>{const a=DT.album,p=dur(a.ms),x=dots(short(by(a),17),p);return{'여름의 끝':a.name,'하얀 밤':a.name,'봄의 안부':a.name,'낙엽 편지':a.name,'여름잠 · 9시간 24분':x,'9시간 24분':p,'여름잠':by(a)}},
climb:()=>{const c=DT.climb,z=(a,b)=>pick3(`${a}위에서 ${b}위`,`No. ${a} to No. ${b}`,`${a}位から${b}位`);return{'낮은 파도':c.name,'은파':by(c),'지난 계절엔 87위였거든요.':pick3(`지난 계절엔 ${c.from}위였거든요.`,`It was No. ${c.from} last season.`,`前の季節は${c.from}位でした。`),'은파 · 87위에서 4위로 올라왔어요.':dots(short(by(c),11),pick3(`${c.from}위에서 ${c.to}위로 올라왔어요.`,`up from No. ${c.from} to No. ${c.to}`,`${c.from}位から${c.to}位に上昇`)),'4위':place(c.to),'87위':place(c.from),
 '87위에서 4위까지':z(c.from,c.to)+pick3('까지','','まで'),'87위에서 4위까지 직행':z(c.from,c.to)+pick3('까지 직행',', no stops','まで直行'),'은파, 이번 여름의 역주행':pick3(`${by(c)?short(by(c),11)+', ':''}${THIS}의 역주행`,`${by(c)?short(by(c),11)+', ':''}${THIS}'s late climber`,`${by(c)?short(by(c),11)+'、':''}${THIS}の急上昇`),'이번 가을 역주행한 곡':pick3(`${THIS} 역주행한 곡`,`The climber of ${THIS}`,`${THIS}急上昇した曲`)}},
song:()=>{const t=DT.top,l=DT.songs,n=lines2(t.name),o={'푸른 오후':t.name,'여름잠 · 152회':dots(short(by(t),18),times(t.plays)),'여름잠 · 42회':dots(short(by(t),18),times(t.plays)),'여름잠':by(t),'152회':times(t.plays),'42회':times(t.plays),'푸른':n[0],'오후':n[1],'이번 여름 1위':pick3(`${THIS} 1위`,`No. 1 ${THIS}`,`${THIS}の1位`),'이번 가을, 많이 들은 노래':pick3(`${THIS}, 많이 들은 노래`,`Most played ${THIS}`,`${THIS}、よく聴いた曲`)};
 ['새벽 산책','낮은 파도','오후의 눈','너머'].forEach((k,i)=>o[k]=l[i+1]?l[i+1].name:'');['36회','31회','24회','19회'].forEach((k,i)=>o[k]=l[i+1]?times(l[i+1].plays):'');return o},
seasons:()=>({}),
bands:()=>{const b=DT.bands;return{'발라드에서 재즈로':b.same?pick3(`한결같이 ${b.first}`,`${b.first}, all along`,`ずっと${b.first}`):b.first===b.last?pick3(`돌아온 ${b.first}`,`Back to ${b.first}`,`${b.first}に帰還`):joinTo(b.first,b.last),'12월 재즈 57%':pick3(`${month(b.lastM)} ${b.last} ${b.share}%`,`${month(b.lastM)}: ${b.last} ${b.share}%`,`${month(b.lastM)} ${b.last} ${b.share}%`),'2026년 장르 변천사':pick3(`${DT.year}년 장르 변천사`,`Genres of ${DT.year}`,`${DT.year}年 ジャンルの移り変わり`),'33,665분':minute(mins(DT.ms))}},
found:()=>{const f=DT.found,h=hours(f.ms),m=month(f.m);return{'모래':f.name,'9월에 처음 듣고 벌써 39시간.':pick3(`${m}에 처음 듣고 벌써 ${h}.`,`First heard in ${m}, already ${h}.`,`${m}に初めて聴いて、もう${h}。`),'9월에 만나 벌써 39시간':pick3(`${m}에 만나 벌써 ${h}`,`Met in ${m}, already ${h}`,`${m}に出会って、もう${h}`)}},
firstday:()=>({'새벽 산책':DT.firstday.name,'소요':by(DT.firstday),'12':String(DT.firstday.n)}),
rivals:()=>{const r=DT.rivals,g=r.ma-r.mb;return{'12시간 차이':pick3((g<108e5?dur(g):Math.floor(r.ma/36e5)-Math.floor(r.mb/36e5)+'시간')+' 차이',`${g<108e5?dur(g):Math.floor(r.ma/36e5)-Math.floor(r.mb/36e5)+' h'} apart`,`${g<108e5?dur(g):Math.floor(r.ma/36e5)-Math.floor(r.mb/36e5)+'時間'}差`),'여름잠이 앞섰어요':pick3(josa(short(r.a,15),'이','가')+' 앞섰어요',short(r.a,15)+' came out ahead',short(r.a,15)+'がリード'),'여름잠':r.a,'소요':r.b,'71시간':hours(r.ma),'59시간':hours(r.mb)}},
quiz:()=>({}),rewind:()=>({'모래성':DT.skipped.name,'은파':by(DT.skipped),'14번 넘김':pick3(DT.skipped.n+'번 넘김',DT.skipped.n+' skips',DT.skipped.n+'回スキップ')}),
encore:()=>({'밤의 정류장':DT.once.name,'새벽 4시 44분에 들었어요.':pick3(`${when(DT.once)} ${clock(DT.once.h,DT.once.min)}에 들었어요.`,`${when(DT.once)}, ${clock(DT.once.h,DT.once.min)}.`,`${when(DT.once)} ${clock(DT.once.h,DT.once.min)}に聴きました。`)})};
function daysRow(n){return pick3(n+'일 연속',n+' days in a row',n+'日連続')}
function afterDays(n){return pick3(n+'일 만에',`After ${n} days`,n+'日ぶり')}
function countries(n){return pick3(n+'개국',n+(n===1?' country':' countries'),n+'か国')}

/** The words of the card being drawn. */
let NOW={},CARD='';
const wordsOf=k=>{CARD=k;NOW=Object.assign(Object.create(null),TABLE[k]?TABLE[k]():{})};
/** A word as plain text, and as markup. Numbers are drawn as they are. */
const say=t=>typeof t!=='string'?String(t):t in NOW?NOW[t]:LA&&SAY[t]?SAY[t][LA-1]:t;
const W=t=>typeof t!=='string'?String(t):t in NOW?esc(NOW[t]):LA&&SAY[t]?esc(SAY[t][LA-1]):t;
/** The real cover where there is one, else the season's drawn sleeve. */
const cover=(x,drawn)=>x&&x.art?`<image href="${x.art}" x="-101" y="-101" width="202" height="202" preserveAspectRatio="xMidYMid slice"/>`:drawn;
