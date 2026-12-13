# MCUtil (Paper 26.3 플러그인)

한국어 사용자용 소규모 마인크래프트 서버의 유틸리티 플러그인. 플러그인 이름 `util`, 메인 클래스 `moe.mchdf.util.Util`.
사용자는 한국어로 대화한다. 답변도 한국어로.

## 빌드·실행

- Java 25 toolchain, Gradle 9.8 (wrapper), Paper API `26.3.build.+` (compileOnly).
- `./gradlew build` → shadowJar까지 만든다. `./gradlew runServer` → `run/`에 테스트 서버(26.3, 2G)를 띄운다.
- HikariCP·sqlite-jdbc는 `plugin.yml`의 `libraries`로 Paper가 받는다. **버전을 바꾸면 `build.gradle`과 `plugin.yml` 둘 다** 고칠 것.
- 테스트 코드는 없다. 확률 확인은 게임/콘솔의 `/gacha simulate <일반|고급> [횟수]`로 한다.
- 운영 서버는 `start.sh`로 돈다: `/restart`가 서버 작업 폴더에 `.restart` 파일을 남기면 start.sh가 다시 켠다.

## 구조 (`src/main/java/moe/mchdf/util`)

- `Util` – onEnable에서 모든 명령·리스너·주기 작업 등록. 상점은 shops.db를 못 열면 상점만 끄고 나머지는 동작.
- `Stealth`, `listener/OpStealthListener`, `command/VanishCommand` – OP는 기본적으로 비OP에게 숨김(엔티티, 탭, 입퇴장/사망/발전과제 메시지, 서버 목록, /list, 탭완성). `/vanish`로 드러냄(PDC `mcutil:revealed`).
- `listener/` – `CommandHideListener`(권한 없는 명령은 목록에서 숨기고 "알 수 없는 명령"으로 응답), `OpSleepListener`(OP는 수면 인원 제외), `OreAlertListener`(다이아·고대 잔해 광맥 발견 알림), `EnchantAnnounceListener`(강한 인챈트/모루 결과 알림), `SidebarListener`(날씨·시간·좌표, 5틱마다), `MotdListener`, `ServerIconListener`(번들된 server-icon.png), `InvSeeGuardListener`.
- `command/` – `/isee` `/esee`(온라인은 실제 인벤토리, 오프라인은 .dat 편집), `/nick`(MiniMessage 색 가능), `/tpa` `/tpaccept` `/tpdeny`(닉네임으로도 지정, 60초 만료), `/sethome` `/home`(1개), `/restart`(보스바 카운트다운, "1h30m"/"10분"), `/stop [메시지]`(바닐라 /stop 대체, 재시작 플래그 안 남김), `/shop`, `/gacha`.
- `offline/` + `nbt/Nbt` – 오프라인 플레이어 .dat를 직접 읽고 씀(자체 NBT 리더/라이터). 현재 서버 버전으로 저장된 파일만 편집, 원자적 쓰기 + `.dat_mcutil_bak` 백업.
- `shop/` – 상점. NPC는 만든 관리자 스킨을 입은 마네킹. 우클릭=거래창, 관리자 Shift+우클릭=편집기. `ShopStore`가 SQLite(`shops.db`, HikariCP)에 저장: 시작 시 한 번 읽고 이후 메모리가 원본, 쓰기는 단일 백그라운드 스레드. 아이템은 Paper item bytes로 저장. 거래별 주간 제한(ISO 주, 월요일 00:00 시작). `ShopMenus`는 열(column) 방식 거래 편집기, `ChatPrompt`는 다음 채팅을 입력으로 받음. 상점 이름은 MiniMessage 허용.
- `custom/` – 가챠 전용 커스텀 아이템(리소스팩 없음, PDC `mcutil:custom_item` 태그로 판별): 수리 키트, 자석 부적, 경험치 보관 병, 광부의 망치(3×3), 벌목 도끼(최대 64), 영혼 보존 부적. `CustomItemListener`가 효과와 제작·인챈트·복제 방지 규칙을 담당.
- `gacha/` – 금고(vault) 가챠. 아래 참고.

## 가챠 (`gacha/`, `/gacha` `/가챠`)

- 바닐라 금고 블록을 관리자가 `/gacha register <일반|고급>`으로 등록. 해당 풀의 전용 열쇠만 받는다. 우클릭은 플러그인이 직접 처리해 즉시 재사용 가능(플레이어당 0.5초 쿨다운).
- 경품은 바로 연 사람 인벤토리로. 금고 위로 튀는 아이템은 줍지 못하는 1초짜리 모형. 인벤토리가 차면 본인만 주울 수 있게 발밑에 떨굼.
- 풀(`GachaPool` enum): `NORMAL`("일반", 가챠 열쇠=TRIAL_KEY) / `OMINOUS`("고급", 불길한 가챠 열쇠). 가중치 합은 **풀마다 정확히 100,000**이어야 하며(1 = 0.001%), 아니면 시작 시 예외.
- 확률표 원본은 Notion "금고 가챠 확률표" 페이지, 플레이어용 공개 페이지는 https://mchdf.notion.site/gacha-pool (`/gacha info`에서 링크). 표를 바꾸면 코드와 Notion을 함께 맞춘다.
- 천장(pity): 전설 50회(일반)/30회(고급), 신화 1000회/300회. 두 카운터는 따로 세고 플레이어 PDC에 풀별로 저장. 같은 뽑기에 둘 다 닿으면 신화가 먼저, 전설 천장은 다음 뽑기로 넘어감. 모든 뽑기는 서버 로그에 기록.
- 등급: 일반·희귀·영웅·전설·신화(`Tier`). 알림 방식은 `GachaAnnouncer` 상단 표(전설·신화는 전체 채팅, 신화는 전원 타이틀·사운드, 폭죽).

## 규칙·주의점

- 플레이어에게 보이는 문구는 한국어, 코드 주석·Javadoc·커밋 메시지는 영어.
- 채팅 서식은 Adventure/MiniMessage. **MiniMessage는 다른 태그의 인자 안에 있는 `<placeholder>`를 해석하지 않는다** → 태그 인자에 들어갈 값은 파싱 전에 문자열로 치환(예: 신화 타이틀의 `{phase}`).
- `<sprite>`(아이템 그림)과 `<head>`(플레이어 얼굴)은 26.3 클라이언트에서 리소스팩 없이 렌더링된다. 바닐라 아이템 이름은 번역 키로 보낸다.
- 조사(을/를)는 받침으로 직접 고른다(`GachaAnnouncer.josa`, `OreAlertListener`).
- 영구 데이터는 대부분 PDC(`mcutil:` 네임스페이스)에 저장. 상점만 SQLite.
- 숨김 상태 관리자는 광맥·인챈트 알림 등 공지 대상에서 빠진다. 새 공지 기능도 이를 따를 것.
- 새 명령은 `plugin.yml`(설명·사용법은 한국어, 한국어 별칭, 권한 `mcutil.*`)과 `Util.onEnable` 양쪽에 등록.
- 커밋: `main`에 바로, 영어 명령형 제목 한 줄 + 무엇이 왜 바뀌었는지 설명하는 본문.
