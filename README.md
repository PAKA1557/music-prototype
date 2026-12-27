# NowAndThen (music-prototype)

> **원작자 표시**
> 이 저장소는 [Bundelldebug](https://github.com/Bundelldebug)가 만든 오픈소스 앱
> **[Prism (prism-music-android)](https://github.com/Bundelldebug/prism-music-android)** 9.5.31 버전을 바탕으로,
> 개인 사용을 위해 수정한 버전입니다. 원본 코드의 저작권은 원작자에게 있으며 [MIT 라이선스](LICENSE)를 따릅니다.
> 원작자의 커밋 기록도 그대로 보존되어 있습니다. 배포 목적이 아닌 개인용 프로토타입입니다.

## 다운로드

**[📥 NowAndThen APK 바로 받기](https://github.com/PAKA1557/music-prototype/raw/main/apk/music-prototype.apk)** (v321)

휴대폰에서 위 링크를 누르면 바로 받아집니다. 같은 키로 서명한 이전 NowAndThen 위에 그대로 업데이트되며(패키지 `com.oneuibook.prism`), 설치할 때 '출처를 알 수 없는 앱' 허용이 필요합니다.

## 원본과 다른 점

| 구분 | 변경 내용 |
|---|---|
| 이름·아이콘 | 앱 이름은 NowAndThen, 아이콘은 새 디자인(테마 아이콘 지원)입니다. |
| 유튜브 뮤직 전용 | 상단의 음악 플랫폼 선택 버튼을 없애고 항상 YouTube Music으로 동작합니다. 스포티파이 메뉴도 숨깁니다. (설정 → 일반 → '유튜브 뮤직 전용'으로 되돌릴 수 있음) |
| 리캡 | 이 앱에서 들은 기록으로 직접 만듭니다. 열 때마다 새로 계산하고, 이름은 지금 계절을 따라 '2026 겨울 리캡'처럼 바뀝니다(겨울은 12월의 연도를 따름). 월·계절·연도·전체 기간을 골라 볼 수 있고, 입구는 보관함 맨 위에 있습니다. |
| 탐색 | 아직 안 들어본 노래만 모은 디깅 화면입니다: 오늘의 발견('새로 추천'으로 다시 고름), 요즘 나온 곡, 새 앨범, 처음 만나는 아티스트. 이미 추천한 곡은 뒤로 미룹니다. 추천된 앨범 커버들이 위쪽 배경에 깔립니다. 맨 아래에서 장르를 고르며, 장르 화면은 커버 한 장을 배경으로 씁니다. 장르는 유튜브 뮤직 공식 '분위기 및 장르' 재생목록을 쓰고, 못 불러오면 장르 본고장 기준으로 검색합니다. |
| 보관함 | 맨 위 리캡 카드 아래에 '좋아요한 곡'과 '최근 재생' 버튼이 있고, 플레이리스트·앨범·아티스트를 종류별로 커버로 나열합니다. '>'를 누르면 전체 목록이 열립니다. 플레이리스트 줄은 이 앱에서 만든 것과 유튜브 뮤직 계정의 것을 번갈아 보여 줍니다. 로그인하지 않았으면 이 앱에서 만든 플레이리스트와 로그인 안내만 나옵니다. |
| 연결 오류 | 유튜브 뮤직 요청이 일시적으로 실패하면 자동으로 최대 2번 다시 시도합니다. 홈/탐색에서 오류 문구를 누르면 다시 불러옵니다. |
| 검색 | '노래' 제목 옆 '>'를 누르면 노래 전체 목록이 열리고, 스크롤하면 계속 불러옵니다. 노래가 아닌 항목이 '노래' 목록에 섞이지 않게 했습니다. 순위는 유튜브 뮤직의 순서, 제목·가수 일치, 재생수, 내 취향을 함께 봅니다(`SearchRank.java`). |
| 추천 믹스 | 홈의 '나를 위한 믹스': 들은 기록(끝까지 들음·건너뜀·최근성)으로 고른 좋아하는 곡 여러 개의 라디오를 합쳐, 여러 라디오에 겹쳐 나온 곡을 우선해 하루 한 번 최대 4개를 만듭니다. 계속 재생되는 라디오에서도 자주 건너뛴 곡·라이브·노래방 버전을 빼고 같은 가수가 몰리지 않게 합니다(`Taste.java`, `Reco.java`). |
| 홈 | 나를 위한 믹스 → 다시 듣기 → 내 플레이리스트 → 맞춤 추천 앨범 → 인기 차트(유튜브 공식 '한국 인기곡 Top100', 순위 표시)만 보여 주고, 내용이 없는 줄은 숨깁니다. 추천 앨범은 큰 커버로 보여 줍니다. 인사말은 휴대폰 시계에 맞춰 아침·오후·저녁·늦은 밤으로 바뀝니다. |
| 가사 싱크 | 단어별 타이밍이 있는 가사(NetEase)를 전체 가사와 글자 단위로 맞춰 LRCLIB의 줄 시작 위에 얹습니다. 단어별 타이밍이 없으면 음절·쉼표·끝음 길이와 주변 줄의 속도로 채움 속도를 추정합니다(`LyricSync.java`). |
| 버벅임 | 목록 썸네일을 표시 크기에 맞춰 디코딩하고 GPU 업로드를 미리 합니다. 화면 전환은 미리 그린 레이어로 움직입니다. 유리 효과 셰이더를 미리 컴파일하고, 가사 스크롤에 관성을 넣었습니다. |
| 진단 | 설정 → 정보 → 진단: 프레임 측정(화면별 끊김 기록)과 진단 정보 내보내기(리캡·탐색·장르 응답 저장)가 있습니다. |
| 가사 번역 | 가사는 원문으로 열리고, 재생 바 바로 위 가운데의 **번역** 버튼을 누르면 LLM이 곡 전체 문맥·슬랭·원곡 문체를 유지해 번역한 뒤 기존 가사 싱크(타임스탬프)에 맞춰 재배치해 보여줍니다(다시 누르면 숨김). 메인 **DeepSeek V4.1-Flash**(`deepseek-flash`), 예비 **Groq Qwen 3.8 27B → GPT-OSS 120B** SSE 스트리밍을 지원하며, 한 번 번역한 곡은 로컬 SQLite DB에 영구 캐싱돼 다음부터는 오프라인에서도 즉시 표시됩니다. API 키는 설정 → 가사에서 Android Keystore로 기기에 암호화 보관합니다. |
| 따로 설치 | 패키지 ID를 `com.oneuibook.prism.mod`로 바꿔 빌드하면 원본 앱 옆에 따로 설치됩니다. 원작자 앱의 자동 업데이트는 이 빌드에서 꺼집니다. |

## 빌드 (Linux / Windows)

외부 라이브러리 없이 JDK 17/21과 Android SDK(build-tools 35.0.0, platforms;android-35)만으로 빌드합니다.

```bash
# Linux
ANDROID_SDK=$HOME/android-sdk ./build.sh

# Windows (PowerShell)
$env:ANDROID_SDK="C:\path\to\android-sdk"; .\build.ps1
```

결과물은 `dist/NowAndThen-v<번호>.apk`(및 `dist/PrismMusic_Android.apk`)입니다. 서명 키 `keystore.jks`는 첫 빌드 때 만들어지며 저장소에 올라가지 않습니다.
**같은 키로 서명해야 업데이트 설치가 되니 키 파일을 따로 보관하세요.** 다른 위치의 키는 `PRISM_KEYSTORE=/경로/키.jks`로 지정합니다.

## 테스트 (Linux)

Robolectric으로 화면·해석 테스트를 실행합니다(JDK 21, Maven 필요).

```bash
ANDROID_SDK=$HOME/android-sdk tests/run_tests.sh
```

---

아래는 원작자가 작성한 원본 README입니다.

## 프리즘 (Prism) — 원본 README

글래스 효과 UI를 가진 안드로이드 음악 앱. 음악 서비스는 Spotify와 기기 음악, 한국어/영어/일본어 지원.
외부 라이브러리 없이 안드로이드 기본 API만으로 처음부터 작성했고, 아이콘·그래픽도 모두 직접 그렸습니다.

### 빌드 / 검사
Gradle 없이 JDK 21 + Android build-tools 35.0.0 + platform android-35 로 빌드합니다.
툴체인 폴더(안에 `jdk21\jdk-21.0.13+9`, `build-tools-35.0.0\android-15`, `platforms-android-35\android-35\android.jar`)를
환경 변수 `PRISM_TOOLCHAIN` 으로 주거나, 프로젝트 폴더의 `toolchain.path` 파일 첫 줄에 적어 두세요(커밋되지 않음).
서명 키 `keystore.jks` 는 첫 빌드 때 자동으로 만들어지며 저장소에는 올라가지 않습니다.
```
.\build.ps1              # → dist\PrismMusic_Android.apk (minSdk 31, targetSdk 35)
.\tests\ui\run.ps1       # Robolectric 네이티브 그래픽 스크린샷 → tests\ui\output\
```

### 음악 소스
- **내 기기 음악**(기본값): 휴대폰에 저장된 음악을 앱이 직접 재생. Spotify 불필요. 상단 알약 왼쪽 버튼 메뉴에서 전환.
- **Spotify**: 아래 설정 후 사용. 앱에서 재생할 수 없는 플레이리스트(Spotify 소유·곡 목록 비공개)는 미리 확인해 숨김.

### Spotify 연결 (최초 1회)
1. https://developer.spotify.com/dashboard 에서 앱 생성, **Web API** 선택
2. Redirect URI에 `prismmusic://callback` 추가
3. (개발 모드) User Management에 본인 Spotify 계정 추가
4. 앱 → 설정 → Spotify → Client ID 입력 → Spotify 연결 (PKCE, Client Secret 불필요)

10밴드 이퀄라이저: 설정 → 재생 → 이퀄라이저 (기기 음악에 적용, 31Hz~16kHz ±12dB, 프리셋).

비트퍼펙트: Android 14 이상 + USB DAC에서 기기 음악을 원본 샘플레이트·비트 깊이로 출력(설정 → 재생).

Spotify 곡은 앱 안의 "Prism" 플레이어(Spotify 공식 Web Playback SDK, 숨김 WebView)에서 재생 — Spotify 앱 설치/실행 불필요.
앱을 최근 앱 목록에서 닫아도 재생 중이면 계속 재생되고, 알림·잠금 화면에서 제어할 수 있습니다.
**Spotify Premium 필요**. 가사는 LRCLIB(설정에서 끌 수 있음).

### 화면 구성
| 화면 요소 | 구현 |
|---|---|
| 떠 있는 글래스 탭바 + 분리된 검색 버블 | `Dock.java`, `Glass.java` — AGSL 셰이더(굴절·색 분산·테두리 빛·부드러운 합치기) |
| 탭 선택 렌즈(끌기·확대, 탭바와 검색 버블이 방울처럼 이어짐) | `Dock` 렌즈 스프링 |
| 스크롤 시 탭바가 [홈 ●][미니 플레이어][검색 ●] 한 줄로 축소 | `Dock.setCollapsed` |
| 미니 플레이어 → 전체 화면 재생기(컨테이너 변형, 앨범아트 이동) / 아래로 끌어 닫기 | `NowPlaying.java` |
| 큰 제목 → 상단 작은 제목 + 점진 블러 | `Page.java`, `Header.java` |
| 버튼에서 자라나는 글래스 메뉴 | `GlassMenu.java` |
| 태블릿: 위쪽 텍스트 탭 + 사이드바, 넓은 하단 플레이어 바 | `Dock.java`, `Sidebar.java` |
| 폴더블 펼친 화면: 오른쪽 세로 탭 또는 태블릿 UI (설정 → 화면) | `Dock.railFor` |
| 홈/탐색/보관함/설정(그룹 목록) | `Pages.java`, `Settings.java` |

앱 업데이트: 설정 → 정보 → 업데이트 확인 (이 저장소의 최신 릴리스 APK를 받아 설치, 하루 한 번 자동 확인).

Spotify는 Spotify AB의 상표이며, 이 앱은 Spotify와 제휴 관계가 없습니다.
