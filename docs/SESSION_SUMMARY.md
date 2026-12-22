# 세션 대화 요약 (v304 ~ v305 & 블루홀 9종 확장 기획)

- **저장소**: `PAKA1557/music-prototype` (NowAndThen Android)
- **최신 버전**: `v305`
- **브랜치 상태**:
  - `main`: `0f0e666` (PR #1 머지 완료, `v305` 최신 반영)
  - `claude/intelligent-pasteur-mthvup`: `1d0dcc9` (`v305`)
- **서명 키**: 원본 릴리즈 키스토어 복원 완료 (`keystore.jks`, SHA-256 `0504c5015db504463799e94eb27a3305411180b02b1f2ed9efedf5fe48769f61` — `v303`과 동일, 삭제 없이 덮어쓰기 설치 가능, gitignore 유지)

---

## 통합 규칙
> 1. **이미지 생성은 전부 Codex(Codex CLI / Codex MCP)에 위임한다.** 내장 이미지 생성기(나노 바나나 등)는 사용하지 않는다.
> 2. **개인용 앱이므로 한국어(`values-ko/strings.xml`) 기준으로만 작업한다.** 불필요한 일본어 등 다국어 번역 작업은 하지 않는다 (`values/strings.xml`은 안드로이드 기본 fallback 배열 길이 유지용으로만 최소 관리).

---

## 1. 완료 및 머지된 작업

### 1) 리캡 4종 랜덤 테마 (`v304`, 커밋 `67d1d07`)
- `RecapThemes.java` 추가, `RecapStory.java` / `RecapStoryTest.java` / `docs/RECAP_NOTES.md` 갱신.
- 4종 테마: **Replay** (Apple Music형), **Wrapped** (Spotify형), **Scrapbook** (YouTube Music형), **Vinyl** (오리지널 LP·영수증).
- 열 때마다 직전과 겹치지 않게 랜덤 배정 + 우상단 `↻` 라이브 전환 버튼 (블루홀에서는 숨김).
- 원본 서명 키로 재서명(`99ba428`) 후 사용자 폰에서 `v303 → v304` 정상 덮어쓰기 설치 확인.

### 2) 백그라운드 재생 중 멈춤 수정 + 모바일 재생 로그 (`v305`, 커밋 `1d0dcc9`)
- **사용자 제보**: YouTube Music 백그라운드 재생 중 곡이 멈춤 + 모바일 채팅에서 진단 `.json` 첨부 불가.
- **원인 및 수정**:
  - `YouTubeMusic.java`: 버퍼링(`pState=3`)·일시정지 구분, visibility 스푸핑 및 "계속 시청하시겠습니까?" 팝업 자동 닫기, 임의 일시정지 자동 재개(최대 3회) 및 리로드, 5초 주기 Java Watchdog + `onRenderProcessGone` 자동 복구.
  - `LocalMusic.java` / `PlaybackService`: `WakeLock` + `WifiLock`, `ACTION_AUDIO_BECOMING_NOISY` 리시버, `AUDIOFOCUS_LOSS_TRANSIENT` 자동 복원.
  - `res/raw/ytm_fx.js`: `AudioContext` 자동 `resume()`.
  - `PlaybackLog.java` + `Diagnostics.java` + `Settings.java`: 설정 → 정보 → 진단 → `재생 로그`.
- **테스트**: `PlaybackStabilityTest` (7) + `ParseTest` (21) + `PrismUiTest` (19) 전체 47/47 통과.
- **PR #1 머지**: `claude/intelligent-pasteur-mthvup` → `main` 머지 완료 (`0f0e666`).

---

## 2. 블루홀 8종 → 9종 확장 기획

### 확정 사항
1. **총 9종 리스너 타입** (`RecapIds` 3×3 그리드 딱 맞춤).
2. **기존 7인방 유지**: `t1` 알트만, `t2` 지피쨩, `t3` 딥쨩, `t4` 그록쟝, `t5` 아모데이, `t6` 젬쨩, `t7` 클쨩.
3. **기존 `t8` (98번 저지 남캐) 영구 삭제**: 절대 복귀시키지 않음.
4. **8번 (`t8`) — 패스트 팔로워: 랩틸리언 저커버그 확정** *(일론 머스크 X자 점프 기각)*
   - 평소엔 멀쩡한 저커버그(회색 무지 티셔츠, 청바지, 텅 빈 미소) — **스탠딩은 비늘 제거하고 눈만 세로 동공**.
   - 다이브 시 관절이 묘하게 꺾이며 도마뱀처럼 미끄러져 내려가는 인외 자세.
   - **일루미나티 삼각형(섭리의 눈) 문양**은 스프라이트에 박지 않고, `RecapHole.java` 코드에서 바닥 그리드 위에 옅고 반투명하게 잠깐 번쩍이게 렌더링.
   - 기각 방향 (반복 금지): AI 래퍼(Copilot/Perplexity), 포켓몬/잼민이 스타일, 무기력한 Wojak 밈, 한국식 양산 모바일게임(똥겜) 일러스트 느낌.
5. **9번 (`t9`) — 트렌드세터 (희귀/얻기 어려움): 아현 (Ahyeon)**
   - **화풍 핵심**: 기존 7인방(4.5등신 카툰/피규어)과 달리 **혼자 화풍이 달라야 함** (사용자 제공 원본 사진과 같은 세련된 반실사/웹툰 일러스트 화풍).
   - **성격**: 긍정적, 성실, MBTI **ISTP**.
   - **관계**: 기존 7인방과 접점 0.
   - **외형**: 검은 로우번 헤어, 실버 체인 초커, 블랙 비대칭 스터드 목폴라, 다크그레이 데님, 어두운 신발.
   - **블루홀 피날레 모션**: **계단 스텝 인** (`walk_a`, `walk_b`, `base`, `step_a`, `step_b` 5컷) — 모두 들어간 뒤 혼자 등장해 보이지 않는 계단을 한 걸음씩 차분하게 밟고 구멍 안으로 내려감.
6. **기존 7인방 서사·모션 강화**:
   - **아모데이**: 운동신경 없는 너드 점프.
   - **그록쟝**: 백플립 대신 쫄아서 쭈그러드는 모션.
   - 7인방 간 기존 관계/무시/반응 연출 강화.

### 블루홀 등장 순서
1. 기존 7인방 상호작용 강화.
2. 첫 번째(**아모데이·알트만**) 다이빙 → **8번(패스트 팔로워: 랩틸리언 저커버그) 즉시 난입** → 나머지 캐릭터들 단체 `!?` 반응 후 각자 고유 모션으로 다이빙.
3. **9번 아현(트렌드세터)**이 마지막에 혼자 **계단 스텝 인**으로 입장.

---

## 3. 에셋 규격
- **카드용 이미지**: `app/src/main/res/drawable-nodpi/prop_type_N.webp`
  - `1024×1024` (또는 `1254×1254`) RGBA 투명 배경 (8번은 3D 비닐 피규어, 9번 아현은 원본 사진의 독자 화풍 유지).
- **블루홀 2D 스프라이트**: `app/src/main/res/drawable-nodpi/hole_tN_*.webp`
  - `448×448` RGBA 투명 배경, 머리 `y≈75` ~ 발끝 `y≈380` (`FEET = 862f / 1024f`) 정렬.
  - 8번(패스트 팔로워): `base`, `face`, `jump`, `dive` (4컷)
  - 9번(아현): `walk_a`, `walk_b`, `base`, `step_a`, `step_b` (5컷, 계단 스텝 인)

---

## v307: 검색·추천·New·가사 싱크

- **검색** (`SearchRank.java`): 예전엔 제목이 똑같기만 하면 무조건 위로 올려 재생수 적은 동명곡이 원곡을 이겼다. 엔진 순위 + 글자 일치 + 재생수 + 취향 점수로 바꿈. 실제 검색 37개로 확인.
- **취향/추천** (`Taste.java`, `Reco.java`, `RecoUi.java`): 하루 한 번(새벽 4시 기준) `filesDir/reco.json`에 저장. New의 '새로 추천'은 믹스를 바꾸지 않는다.
- **가사** (`LyricSync.java`):
  - NetEase `search/get/web`은 암호화된 응답을 줘서 단어별 타이밍을 하나도 못 받고 있었다 → `search/get` + `song/lyric/v1`.
  - 단어별 타이밍은 서양·일본 곡 일부에만 있고 한국 곡엔 드물다. 없으면 추정 채움을 쓴다. 정답이 있는 약 80곡에서 단어 시작 오차 평균 442 → 377ms(한국어 454 → 356ms), 0.5초 넘게 틀린 단어 27 → 20%(한국어 28 → 17%).
  - 다른 버전의 가사가 도입만 맞고 뒤에서 어긋나는 경우는 줄마다 되돌려 맞추고, 가사 자체가 다르면(예: 일본어판) 쓰지 않는다.
- **테스트**: ParseTest 33, PrismUiTest 20, PlaybackStabilityTest 7, RecapStoryTest 6, ListenTest 5, EqualizerTest 5, RecapUiTest 3 = 79개 통과.
