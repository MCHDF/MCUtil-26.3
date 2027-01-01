# MCUtil (Paper 26.3 플러그인)

한국어 사용자용 소규모 마인크래프트 서버의 유틸리티 플러그인. 플러그인 이름 `util`, 메인 클래스 `moe.mchdf.util.Util`.
사용자는 한국어로 대화한다. 답변도 한국어로.

## 빌드·실행

- Java 25 toolchain, Gradle 9.8 (wrapper), Paper API `26.3.build.+` (compileOnly).
- `./gradlew build` → shadowJar까지 만든다. `./gradlew runServer` → `run/`에 테스트 서버(26.3, 2G)를 띄운다.
- HikariCP·sqlite-jdbc는 `plugin.yml`의 `libraries`로 Paper가 받는다. **버전을 바꾸면 `build.gradle`과 `plugin.yml` 둘 다** 고칠 것.
- 버전은 `gradle.properties`의 `version`에 빌드 때 git 커밋 해시가 붙는다(`1.0.0+29678a6`, 커밋 안 한 변경이 있으면 `-dirty`). 서버에서 `/version util`로 어느 커밋인지 확인.
- 릴리즈: `gradle.properties`의 `version`(세 자리, `1.0.0`)을 올려 커밋·푸시한 뒤 같은 버전의 태그 `v1.0.0`을 푸시하면 GitHub Actions(`.github/workflows/release.yml`)가 빌드해서 GitHub 릴리즈에 jar를 올린다. 태그와 `version`이 다르면 실패한다.
- 테스트 코드는 없다. 확률 확인은 게임/콘솔의 `/gacha simulate <일반|상위> [횟수]`로 한다.
- 운영 서버는 `start.sh`로 돈다: `/restart`가 서버 작업 폴더에 `.restart` 파일을 남기면 start.sh가 다시 켠다.

## 구조 (`src/main/java/moe/mchdf/util`)

- `Util` – onEnable에서 모든 명령·리스너·주기 작업 등록. 상점은 shops.db를 못 열면 상점만 끄고 나머지는 동작.
- `Stealth`, `listener/OpStealthListener`, `command/VanishCommand` – OP는 기본적으로 비OP에게 숨김(엔티티, 탭, 입퇴장/사망/발전과제 메시지, 서버 목록, /list, 탭완성). `/vanish`로 드러냄(PDC `mcutil:revealed`).
- `listener/` – `CommandHideListener`(권한 없는 명령은 목록에서 숨기고 "알 수 없는 명령"으로 응답), `OpSleepListener`(OP는 수면 인원 제외), `OreAlertListener`(다이아·고대 잔해 광맥 발견 알림), `EnchantAnnounceListener`(강한 인챈트/모루 결과 알림), `SidebarListener`(날씨·시간·좌표, 5틱마다), `MotdListener`, `ServerIconListener`(번들된 server-icon.png), `InvSeeGuardListener`.
- `command/` – `/isee` `/esee`(온라인은 실제 인벤토리, 오프라인은 .dat 편집), `/nick`(MiniMessage 색 가능), `/tpa` `/tpaccept` `/tpdeny`(닉네임으로도 지정, 60초 만료), `/sethome` `/home`(1개, 이동마다 귀환의 깃털 1개), `/restart`(보스바 카운트다운, "1h30m"/"10분"), `/stop [메시지]`(바닐라 /stop 대체, 재시작 플래그 안 남김), `/shop`, `/gacha`, `/조각`(`/shard`), `/수령함`(`/claim`), `/부적`(`/charm`), `/던전`(`/dungeon`), `/점검`(`/maintenance`).
- `Maintenance` + `command/MaintenanceCommand` – `/점검 <던전|가챠|상점|조각|전체> <켜기|끄기>`. 점검 중인 기능은 `mcutil.maintenance.bypass`(OP) 없는 사람이 새로 시작하지 못한다(던전 입장, 금고 우클릭, 상점 거래창, 조각 화면). 켤 때 열린 상점·조각 창은 닫고, 진행 중인 던전 판은 끝까지 간다. 상태는 config.yml `maintenance`에 저장. 플레이어가 쓰는 새 기능도 `Maintenance.Feature`에 추가하고 시작 지점에서 `Maintenance.blocks`를 부를 것.
- `offline/` + `nbt/Nbt` – 오프라인 플레이어 .dat를 직접 읽고 씀(자체 NBT 리더/라이터). 현재 서버 버전으로 저장된 파일만 편집, 원자적 쓰기 + `.dat_mcutil_bak` 백업.
- `shop/` – 상점. NPC는 만든 관리자 스킨을 입은 마네킹. 우클릭=거래창, 관리자 Shift+우클릭=편집기. `ShopStore`가 SQLite(`shops.db`, HikariCP)에 저장: 시작 시 한 번 읽고 이후 메모리가 원본, 쓰기는 단일 백그라운드 스레드. 아이템은 Paper item bytes로 저장. 거래별 주간 제한(ISO 주, 월요일 00:00 시작). `ShopMenus`는 열(column) 방식 거래 편집기, `ChatPrompt`는 다음 채팅을 입력으로 받음. 상점 이름은 MiniMessage 허용.
- `custom/` – 플러그인 아이템 32종(가챠 경품 29종 + 일반 인장·상위 인장·조각). 리소스팩 없음, PDC `mcutil:custom_item` 태그로 판별. `CustomItem`(정의·로어), `Keys`(공용 PDC 키), `Bound`(귀속), `Durability`(망치·도끼 자체 내구도), `Backpacks`(배낭 서버 저장). 리스너는 역할별: `BindingListener`(귀속), `ItemGuardListener`(제작·모루·양조 등 바닐라 용도 차단), `UsableItemListener`(우클릭·소모 아이템), `CharmListener`(자석·수선·영혼 보존·불멸 부적, 자석 부적은 손에 들고 Shift+우클릭으로 켜고 끔(아이템 PDC `magnet_off`), 사망 처리, 이펙트), `ToolListener`(망치·도끼·낫), `BackpackListener`, `GuardianSpirit`(수호 정령).
- `store/PlayerStore` – 오프라인에서도 접근해야 하는 플레이어별 데이터(`plugins/util/players/<uuid>.yml`): 수령함, 계속형 아이템 보유 기록(중복 판정), 뽑기 기록, 배낭 내용물.
- `gacha/` – 금고(vault) 가챠. 아래 참고.
- `dungeon/` – 절차적 생성 던전(`/던전`). 아래 참고.

## 가챠 (`gacha/`, `/gacha` `/가챠`)

- 바닐라 금고 블록을 관리자가 `/gacha register <일반|상위>`로 등록. 해당 풀의 전용 열쇠만 받는다. 우클릭은 플러그인이 직접 처리해 즉시 재사용 가능(플레이어당 0.5초 쿨다운).
- 열쇠 차감 → 천장 갱신 → 결과 확정 → 지급을 연출 전에 끝낸다. 경품은 연 사람에게 귀속되어 인벤토리로, 가득 차면 수령함(`/수령함`)으로. 금고 위로 튀는 아이템은 줍지 못하는 1초짜리 모형.
- 풀(`GachaPool` enum): `NORMAL`("일반", 일반 가챠 열쇠=TRIAL_KEY) / `UPPER`("상위", 상위 가챠 열쇠=OMINOUS_TRIAL_KEY, id는 예전 그대로 `ominous`). 뽑기는 등급 → 등급 안 경품 순서. **등급 가중치 합은 풀마다 정확히 100,000**(1 = 0.001%), **등급 안 비율 합은 등급마다 정확히 100**(두 풀 공통)이어야 하며 아니면 시작 시 예외.
- 확률표 원본은 Notion "금고 가챠 확률표" 페이지(B안), 플레이어용 공개 페이지는 https://mchdf.notion.site/gacha-pool (`/gacha info`에서 링크). 표를 바꾸면 코드와 Notion을 함께 맞추고 `GachaPool.TABLE_VERSION`을 올린다(기록에 남는다).
- 천장(pity): 전설 120회(일반)/30회(상위), 신화 2,000회/400회. 일반 뽑기 전설은 소프트 천장: 1.33%, 101회째부터 매번 +5%p(늘어난 만큼 일반·희귀·영웅이 같은 비율로 줄고 신화는 그대로). 두 카운터는 따로 세고 플레이어 PDC에 풀별로 저장. 같은 뽑기에 둘 다 닿으면 신화가 먼저, 전설 천장은 다음 뽑기로 넘어감.
- 계속형 아이템 중복(보유 기록 기준, 배낭은 3번째부터)은 뽑는 순간 같은 값의 조각으로. `/조각`에서 분해(희귀 1·영웅 4·전설 16·신화 64), 조각 240개로 신화 선택.
- 모든 뽑기는 서버 로그, `plugins/util/gacha-pulls.log`, 플레이어 기록(`/가챠 기록`)에 남는다. `/가챠 지급 <닉네임|전원> <일반|상위> <개수>`는 이벤트 열쇠(기록에 "이벤트").
- 가챠 아이템·인장·조각은 받은 사람에게 귀속(열쇠는 아님). 관리자는 `/가챠 귀속 <해제|닉네임>`으로 손에 든 아이템 묶음의 귀속을 풀거나(누구나 가질 수 있게) 다른 사람에게 옮긴다(`Bound.unbind`·`bind`, 서버 로그에 남음). 중복 판정용 보유 기록(`PlayerStore.owned`)은 `/가챠 보유 <닉네임> [삭제 <아이템|전체>]`로 보고 지운다(오프라인도 가능, 로그에 남음). 상점 거래창은 보는 사람에게 귀속된 모습으로 재료·상품을 보여 준다(`ShopManager.personal`). 열쇠는 상점에서 인장 + 재료로 판다(관리자가 상점 편집기에서 구성).
- 등급: 일반·희귀·영웅·전설·신화(`Tier`). 알림 방식은 `GachaAnnouncer` 상단 표(전설·신화는 전체 채팅, 신화는 전원 타이틀·사운드, 폭죽).

## 던전 (`dungeon/`, `/dungeon` `/던전`)

- 설계 원본은 Claude 디자인 캔버스 "가챠 전용 아이템"의 "던전 개편" 페이지(개요, 보스, 몹과 드랍, 파워업, 보물 방, 상점, 비밀 방 보드). 전용 공허 월드 `mcutil_dungeon` 하나를 재사용하고, 판(파티 1~4명의 한 번 입장)마다 2,000블록 간격의 슬롯을 하나 쓴다. 슬롯은 방을 다 지운 뒤에야 반납한다. 진행 상태(`DungeonRun`)는 판별로 따로라 여러 파티가 동시에 돌 수 있다.
- **코어와 모듈**: 코어(`DungeonManager` + `Core*`)가 층 생성, 전투 방 진행, 은화 지갑, 피해 처리, 사망·관전, 핫바 규칙을 맡고 `DungeonApi`를 구현한다. 기능은 모듈 10개(`PowerModule`, `SecretModule`, `TreasureModule`, `ShopModule`, `MobModule`, `BossModule`, `RecordModule`, 모드 화면을 맡는 `ModHud`·`ModMap`·`ModGear`, 파일 이름 접두어로 구분)가 `DungeonModule` 훅과 방 종류별 `RoomHandler`로 붙는다. 모듈끼리는 `Services`의 인터페이스로만 부르고, 코어는 `DungeonApi`로만 부른다. 등록 순서는 `DungeonModules.create`(치명타를 막는 `onLethal` 순서이기도 하다).
- **모듈이 지킬 것**: 플레이어 수치(피해·받는 피해·속도·최대 체력·은화 배율 등)는 `PlayerState.stats`(`Stats`, 출처 id는 모듈 이름 접두어)에 넣고 속성이 바뀌면 `api.refreshStats`. 회복은 `api.heal`, 은화는 `api.earnSilver`/`dropSilver`/`addSilver`/`spendSilver`, 무기 외 추가 피해는 `api.damage`(적중 훅을 다시 부르지 않는다). 방에 딸린 엔티티는 `api.track`. 이벤트 우선순위 약속은 `DungeonModule` Javadoc(LOW 몹·보스 피해 설정 → NORMAL 플레이어 공격 → HIGH 받는 피해 → HIGHEST 치명타·보스 체력).
- **깊이 D**(`run.depth`, `Depth`): 이번 판에서 몇 번째 층인지, 회차가 넘어가도 이어 센다. 구간(얕은 곳 D1~2, 중간 D3~4, 깊은 곳 D5~8, 심연 D9~)으로 보스·몹·무기 단계·파워업 희귀도가 열리고, 은화와 가격은 ×1.15^(D−1). 전투 방 몹이 떨어뜨리는 은화는 여기에 ×(1 + 0.10×(D−1))를 더 곱한다(`MobPlanner.MOB_SILVER_GROWTH`, 몹 물량이 느는 속도와 같음. 방 클리어·보스·보물·비밀 방 은화와 따로 소환된 몹은 제외). 보스 체력은 구간 표·구간 안 층당 ×1.08에 더해 ×(1 + 0.15×(D−1))로 는다(`BossZone.depthHealth`, 회차·파티 배율과 별도). 보스는 깊이 구간의 풀에서 고르고(`BossModule.pick`), D2부터 10% 확률로 다음 구간의 "강한" 보스가 나온다. 단 심연 보스 풀은 깊이가 아니라 3회차부터 열리고(`BossModule.AWAKENED_FROM_RUN`, 그 전엔 D9 이상이어도 깊은 곳 풀, 강한 보스로도 안 당겨 옴), 3회차부터는 어느 구간의 보스든 모두 각성형이다. 3회차부터 회차의 마지막 층은 공허의 여왕 자리다(아래 "공허의 여왕"). 그런 회차가 시작되면 채팅 경고와 "각성의 회차" 타이틀·사운드로 알린다(`BossModule.onRunStart`). 보스 체력·공격 수치는 여전히 깊이 구간 기준.
- **회차 성장**: 적은 회차마다 체력 +50%·공격 +25%(몹 `MobPlanner`, 보스 `BossZone.runHealth`·`runAttack`). 플레이어는 2회차부터 회차 가호(`CoreRunBlessing`, 출처 `core:run_blessing`)로 회차마다 피해 ×(+30%)·받는 피해 ÷(1+15%)·최대 체력 +2·파워업 공격력 상한 +30%p(`Stats.DAMAGE_CAP_BONUS`)를 받고, 1회차는 영향 없음. 파워업 보너스: 입장 첫 층을 뺀 모든 새 층 시작에 현재 구간 파워업 3개 중 1개, 새 회차 첫 층에는 그 대신 귀함 이상 4개 중 2개를 고른다(`PowerModule.FLOOR_BONUS_PICK`·`RUN_BONUS_PICK`·`onFloorStart`). 층·회차 보너스와 던전 축복은 제단 없이 플레이어 앞에 열리므로, 고르지 않고 멀어지거나 쓰러져 연출이 닫히면 그 자리에 본인에게만 보이는 빛나는 별(`BonusPedestal`)이 남고 우클릭으로 같은 후보를 다시 연다. 고르지 않은 채 층을 넘어가면 그 보너스는 사라진다.
- 층: 7×7 격자에 방 8~12개(랜덤 워크 → BFS → 가장 먼 막다른 방이 보스). 전투 방은 거리 순으로 쉬움·보통·어려움 3등분, 상점은 매 층 1개 이상, 보물 방은 1~2개, 비밀 방은 구간 확률로 0~2개를 추가 방으로 붙인다(금 간 벽을 근접 3번이나 투사체 1번, 폭탄으로 연다). 회차는 3~5층. 방은 21×9×21(내부 19×19), 틱당 1개씩 짓고 지운다. 층은 두 Y 높이를 번갈아 써서 다음 층을 먼저 짓고 이전 층을 지운다.
- 전투 방 진행: 서 있는 파티원 전원이 들어와야 문이 잠기고 전투가 시작된다(보스 방은 15초 뒤 나머지를 입구로 데려옴). 웨이브가 2개 이상인 방은 보스바에 "웨이브 2/3 · 남은 적 n"을 띄우고, 깬 웨이브와 현재 웨이브에서 잡은 비율만큼 채운다(`MobWaves.updateBar`, 모드 유저에게는 안 보내고 `ModHud`가 `Wire.Wave`로 알린다). 안 깬 전투 방에서 아무도 안 가 본 방으로 이어지는 문은 깰 때까지 검은 유리로 막는다(`Room.sealed`, `DungeonManager.sealPaths`): 한 명이 밖에서 기다리는 사이 다른 사람이 전투 방을 지나 상점·보물 방으로 가는 꼼수 방지. 들어온 쪽(가 본 방)과 시작 방 쪽 문은 열려 있고, 다른 길로 그 방에 가 보면 열린다. 탐지의 종(`CoreSecrets.reveal`)은 숨은 비밀 방을 지도(`Room.revealed`)와 빛나는 벽으로 알려 준다.
- 피격 무적 시간: 던전 몹·보스(아군 제외)는 첫 피해 때 `setMaximumNoDamageTicks(0)`이 되어 모든 피해가 들어간다(`DungeonManager.onCreatureDamaged`). 대신 같은 플레이어의 근접 타격은 공격 게이지가 절반 이상 찼을 때만 인정된다(`spammed`, 같은 틱의 휩쓸기는 모두 인정). 플레이어의 무적 시간은 그대로. 몹(보스 제외)은 공격 직후 숨을 고른다(`MobBrains.Recover` 목표가 이동을 붙잡아 바닐라 공격 목표를 멈춤): 근접 타격 뒤 28틱(약 1초 → 1.4초 간격), 발사 뒤 12틱. 활 쏘는 몹은 목표가 멈추면 바닐라 발사 간격(해골 40·늪 궁수 70·환술사 20틱)을 잊고 바로 다시 당기므로, 그 간격이 끝날 때쯤부터 붙잡는다(`MobBrains.recoverFromShot`). 보스전의 슬라임·마그마 큐브(끈적 군주와 조각)는 접촉 피해가 같은 플레이어에게 30틱(1.5초)에 한 번만 들어간다(`BossFight.CONTACT_COOLDOWN`, 바닐라는 무적 시간마다 0.5초).
- 다음 층으로: 층 보스를 잡으면 방 가운데 자석석이 생긴다. 파티는 투표로 넘어간다(`DungeonManager.voteExit`·`tickExitVote`): 우클릭이 찬성, 서 있는 전원이 찬성하면 바로, 첫 찬성 60초 뒤 절반 이상이면 출발(아니면 투표 종료). 보스 파워업을 안 고른 사람 이름을 알려 주고, 찬성 안 한 사람에게 액션바로 진행 상황을 띄운다. 혼자면 바로 출발(파워업을 안 골랐으면 한 번 되묻는다). 회차 마지막 층은 귀환·계속 창을 연다.
- 은화: 몹·방 클리어·보스·보물 방·비밀 방에서 철 너깃 더미로 떨어지고, 누가 주워도 서 있는 파티원 전원이 같은 양을 받는다(지갑은 개인별, 90초 뒤 소멸, 방 클리어 3초 뒤 자동 회수). 판을 나가면 사라진다.
- 핫바: 1번 무기, 2~6번 소모품, 7번 파워업 표시, 8번 보상 가방, 9번 포기, 왼손 유물(F키로 사용). MCUtil 모드 유저는 소모품이 2~5번 네 칸뿐이고(`DungeonItems.lastConsumable`) 무기를 든 채 1~4키로 바로 쓴다(`ModHud`가 `Wire.Hud`를 보내고 `Wire.Use`·`Wire.Discard`를 받음, 물약도 마시는 시간 없이 바로). 모드 유저에게 가는 칸 번호 문구는 `DungeonItems.consumableKeys`로 쓴다. `/던전 스탯`(`DungeonManager.showStats`)은 무기·주는/받는 피해 배율·체력·기타 수치·진행 상황을 채팅으로 보여 주고, 7번 칸 파워업 목록 끝의 [내 스탯 보기] 버튼이 이 명령을 연다.
- 유물 16종(`RelicType`, 왼손에 하나): 앞의 8종은 모드 없이도 F키로 쓰고(`RelicUse`), 뒤의 8종(`modOnly`)은 MCUtil 모드가 있어야 쓴다(모드가 없는 사람의 받침대에는 안 나온다). 나중 버전의 모드에 들어간 유물은 `RelicType.since`에 그 버전을 적는다: 그보다 낮은 모드는 그림도 F키 처리도 없어서 받침대에 안 나오고 연습 메뉴에서도 받을 수 없다. 모드가 `ModLink.NEEDED`보다 낮은 사람에게는 접속할 때 한 번 채팅으로 업데이트를 권하니, 새 유물처럼 새 모드가 있어야 하는 것을 넣으면 이 값도 올린다. 모드가 있는 사람은 F키 패킷 대신 `Wire.RelicUse`로 무엇을 했는지 알리고, 16종 모두 유물마다 하나인 `RelicSkill`이 처리한다(`RelicSkills`가 관리, 한 번의 사용은 `RelicCast`). 클라이언트가 보낸 값은 모두 서버가 다시 확인한다(쿨다운·거리·시야·방, 잠긴 전투 방은 어떤 유물로도 드나들 수 없음). 연출은 `Wire.RelicFx`로 같은 판의 모드 사용자에게 보내고, 바닐라 파티클은 모드가 없는 사람에게만 보인다(소리는 모두에게). 메시지 규격은 모드 저장소의 `docs/relics.md`이고 수치를 바꾸면 그 문서도 고친다. 몹을 멈추거나 끌고 가는 일은 `RelicHold`로 한다(AI를 직접 끄지 말 것). 붙잡힌 몹(`RelicHold.isHeld`)은 스스로 능력을 쓰거나 순간이동하지 않고, `MobWaves.keepInPlay`도 되돌려 놓지 않는다.
- 던전 장비창(MCUtil 모드, `ModGear`): 모드가 있는 플레이어가 E로 여는 창으로, 인벤토리·보상 가방·포기 아이템을 대신한다. 열려 있는 동안 `Wire.Gear`를 보낸다. 내용은 각 모듈이 `DungeonModule.gear`에서 자기 몫을 `GearSheet`에 채우고, 능력치와 출처별 내역은 `GearStats`가 `Stats.shares`로 만든다(새 `Stats` 출처 id를 만들면 `GearStats.name`에 이름도 넣는다).
- 파워업 고르기는 상자 창이 아니라 월드 안 연출이다(`PowerStage*`, 설계는 Claude Doc "파워업 제단 연출 구현 인수인계"). 봉인이 흔한 것부터 깨지고(우클릭으로 건너뜀), 바라보는 후보만 커지며 설명판이 뜨고, 우클릭하면 7번 칸으로 날아온다. 고르는 사람에게만 보인다(엔티티는 `setVisibleByDefault(false)`, 조명은 가짜 블록 변경). `Services.powerUps.openPick(player, spec, site)`의 `site`는 클릭한 것 아래 바닥 한가운데이고, 없으면 플레이어 앞에 연다. 연출 중(`choosing`)에는 그 플레이어의 우클릭이 모두 연출 것이라, 우클릭에 반응하는 새 기능은 먼저 `choosing`을 확인할 것. 후보·다시 뽑기 여부는 `PowerState.offers`에 남아 닫았다 열어도 같고, 지급은 연출보다 먼저 끝낸다.
- 공격 이펙트: 타격 순간의 연출은 파티클보다 디스플레이 엔티티(`DisplayFx`: 충격파 고리 `shockwave`/`pulse`, 파편 `debris`, 휘두르기 궤적 `sweep`/`spin`, 솟는 가시 `spikes`, 기둥 `column`, 광선 `beam`/`ray`, 아이템 조각 `burst`, 바닥 장판 `patch`, 공중 고리 `ring`, 투사체 꼬리 `trail`, 날아가는 칼날 `slashWave`, 직접 움직이는 조각 `orb`)로 그린다. 연출 전용이고 스스로 사라진다. 보스는 `strike`·`slash`가 자동으로 `impact`·`sweep`을 그리고(재질은 보스별 `debris`·`blade`), 남는 장판은 `puddle`로 표시한다. 플레이어 무기 타격·특성은 `WeaponFx`(단계가 오를수록 화려, 근접은 게이지가 거의 찬 타격만), 무기 파워업은 `PowerEffects`가 그린다. 무기 연출은 MCUtil 모드가 있는 사람에게는 `Wire.WeaponFx`로 알리기만 하고 모드가 직접 그린다(뜻은 모드 저장소의 `docs/weapons.md`): 모드가 같은 것을 그리면 디스플레이는 `DisplayFx.plainly(...)` 안에서, 파티클은 `Onlookers.particles`로 만들어 모드가 없는 사람에게만 보인다. 새 패턴·몹 공격·무기 효과도 이를 따를 것.
- 엄폐: 보스의 원형 타격(`blast`/`strike`)과 부채꼴(`inFan`/`slash`)은 공격 중심과 플레이어 사이를 벽·기둥이 가로막으면 맞지 않는다(`BossFight.covered`, 다리와 머리가 둘 다 가려져야 엄폐). 지속 장판(`hazard`)과 방 전체 공격은 막히지 않는다. 경고 판은 기둥 뒤까지 그려진다.
- 그로기(`BossFight.addStagger`): 보스에게 준 피해(보호막에 막힌 것 포함, 상한 적용 후)가 최대 체력의 30%(D1)~45%(D9부터, 그 사이는 고르게 증가, `BossZone.staggerShare`)만큼 쌓이면 4초 동안 그로기(패턴 취소, 정지, 받는 피해 ×1.3, 머리 위 별). 다음 그로기에 필요한 양은 ×1.25씩 는다. 기절·페이즈 전환·등장 중에는 쌓이지 않는다. 보스바 이름에 게이지(■ 5칸)가 보인다. MCUtil 모드가 있는 사람에게는 바닐라 보스바를 띄우지 않고 보스전 상태를 `Wire.Boss`로 보낸다(`ModBoss`, 바뀔 때마다 바로). 지도·회차 정보·층 카드는 `ModMap`이 `Wire.Floor`·`Wire.Info`·`Wire.Card`로 보내고, 카드가 뜨는 때에는 모드 유저에게 바닐라 타이틀을 띄우지 않는다. 기존 기절(`stun`)을 그대로 쓴다.
- 보스 등장: 보스는 파티가 들어온 문(`Room.enteredBy`, 전원이 밖에 있으면 지움)을 바라보고 나타난다. 등장(`State.INTRO`) 중에는 피해를 받지 않고 밀리지 않는다. 길이는 60틱이고, 등장 장면을 볼 수 있는 모드(`BossFight.ENTRANCES_SINCE`부터)를 쓰는 사람이 한 명이라도 있으면 보스별 길이(`BossType.entrance`초)다. 그 사람에게는 제목과 위더 소리 대신 `Wire.Entrance`를 보내고, 방이 바뀌는 모습과 걸어 나오는 동작은 모드가 그린다(뜻은 모드 저장소의 `docs/entrances.md`). 서버에서 보스는 처음부터 제자리에 서 있다. 연습 메뉴로 부르면 부른 사람이 서 있는 남쪽을 본다.
- **공허의 여왕**(`BossVoidQueen`, 규칙과 메시지의 설명은 모드 저장소의 `docs/queen.md`): 싸움 전체를 MCUtil 모드가 그리는 보스(`BossType.drawn`)라서, 판에 있는 전원의 모드가 인사(`Wire.Hello.draws`)에서 그릴 수 있다고 한 때에만 나온다(`ModLink.draws`, 층을 배치할 때와 방에 들어설 때 두 번 확인). 한 명이라도 아니면 그 층에는 보통 보스가 나온다. 보이지 않는 것에 맞는 사람이 없어야 하기 때문이다.
  - 규칙(체력, 다음에 올 막, 누가 맞았는지)은 플러그인이, 보이고 들리는 것은 모드가 맡는다. 이 싸움에는 플러그인이 내는 파티클·소리·타이틀·디스플레이가 없다. 둘이 맞아야 하는 시각·위치·크기는 모두 `mod/QueenActs`에 있고, 이 파일과 `mod/Wire`는 모드 저장소 `net/`의 같은 이름 파일과 `package` 줄만 빼고 글자 그대로 같아야 한다(바꾸면 둘 다).
  - 패턴이 아니라 시계로 돈다: 막(`QueenActs.Act`)이 쉬지 않고 이어지고, 틱 수가 아니라 실제 시간으로 잰다(`tick`은 매 틱 불린다). 맞았는지는 사람마다 자기 화면에서 본 때(핑만큼 전, 최대 0.3초)를 기준으로 `QueenBlows`가 지난번에 본 뒤의 시간 전체를 계산한다. 서버가 멈췄다 이어지면 모드가 이미 보여 준 만큼과 그 뒤 0.5초 동안은 아무도 맞지 않는다(이미 피한 것을 한 번 더 보게 되므로).
  - 여왕의 체력은 바닥에 꽂힌 수정이나 청록 꽃잎을 쳐서 돌려보내거나, 드러난 심장을 때려야 준다. 그 밖의 때에는 몸이 닿지 않는 곳에 있다. 클라이언트는 이것들을 엔티티로 알지 못하므로 휘두르기는 `QueenSwing`이 계산하고(`BossFight.onSwing`), 화살·삼지창·공명포는 클라이언트에 알리지 않는 몸(`BossFight.ghost`, `DungeonKeys.GHOST`)을 맞힌다.
  - 언제나 각성형이고, 강한 기운과 특성이 없다. 피해가 쌓여서 되는 그로기도 없다. 체력바의 그로기 칸은 되돌려 보낸 수정의 수(셋이 되면 다음 막에 심장이 드러난다)이고, 심장이 드러난 동안은 남은 시간이다(`gauge`, `helpless`). 체력 20%에서 피해가 멈추고 각성이 이어지며, 이때 회복하지 않는다.
- 각성 페이즈(각성형 보스가 체력 20% 아래로 내려가면 시작): 들어가는 순간 최대 체력의 50~75%를 무작위로 회복한다(`BossZone.AWAKENED_HEAL_MIN`·`MAX`). 각성 페이즈에는 그로기가 없다(게이지를 비우고 쌓지 않음).
- 던전 상점: 물건·값·구매 규칙은 `ShopDeals`(재고는 사람마다 따로인 `ShopStock`)에 있고, 창은 두 가지다. 모드가 없으면 상자 창(`ShopMenu`), MCUtil 모드가 있으면 `ModShop`이 `Wire.Shop`을 보내 모드가 가판대 창을 그린다. 모드의 `Buy`·`Reroll`은 클릭과 똑같이 `ShopDeals`로 검사한다(창 번호, 다시 뽑은 횟수, 상인의 방에 있는지까지). 새 규칙은 `ShopDeals`에 넣어 두 창이 같게 할 것.
- 방어구(`ShopArmor`): 입장 때 가죽 갑옷(받는 피해 −25%), 상점마다 다음 단계 하나를 판다(사슬 −35% D1~, 철 −45% D3~, 다이아몬드 −55% D5~). 입은 갑옷은 겉모습일 뿐 바닐라 방어력은 지워 두고, 보호는 `Stats`의 `TAKEN_MULT`(출처 `shop:armor`)로 준다. 파워업의 받는 피해 감소 상한(40%)과는 따로 곱해진다.
- 무기 5종(`WeaponFamily`): 검·도끼·활·삼지창·공명포. 플레이어의 화살·던진 삼지창은 파티원과 아군을 뚫고 지나간다(`ShopModule.onFriendlyHit`). 공명포(`WeaponResonance`)는 메아리 조각에 `Consumable` 컴포넌트를 붙여 활처럼 모으고(`PlayerStopUsingItemEvent`로 뗀 순간을 안다), 벽에서 멈추는 일직선 음파(사거리 기본 9, 공명포 전용 파워업 "멀리 울림" 1개당 +3·최대 4개로 21까지, `WeaponResonance.range`·`Stats.Stat.RESONANCE_RANGE`)(연출은 길이와 상관없이 고리 10개·음파 12개까지)로 경로의 몹을 모두 때린다(0.5초 뒤 50% 잔향, 파티원·아군은 통과). 피해는 그 순간만 있는 보이지 않는 화살을 직접 원인으로 넣어(`PLAYER_ATTACK`, 표시 `DungeonKeys.RESONANCE`) 원거리 적중 훅·무기 특성·파워업이 활과 똑같이 돈다. 연출은 `DisplayFx`의 `orb`·`ring`·`fling`. 충전은 1단계 1.25초에서 단계마다 0.05초씩 줄어 6단계 1초이고, 공격 속도 수치(`Stats.Stat.ATTACK_SPEED`: 광전사·빠른 손 카드·서두름의 가호)만큼 더 짧아지되 0.75초 아래로는 안 간다(`WeaponResonance.chargeTicks`). 날랜 손은 근접 전용(`Stat.MELEE_ATTACK_SPEED`)이라 활·공명포에는 안 나온다(`PowerType.fitsFamily`). 대신 공명포 전용 파워업 "과충전"(보통, 최대 4개): 다 찬 뒤 0.5초(`OVERCHARGE_TICKS`) 더 모으면 피해가 개수당 최대 +25%까지 선형으로 오르고 잔향도 같은 배율(`Stat.OVERCHARGE`).
- 무기 단계 6개(낡은·벼린·명장의·전승의·신화의·태초의, 피해는 4단계 대비 5단계 ×1.2·6단계 ×1.45). 상점·보물 방의 단계는 `WeaponSpec`의 표: 1회차는 깊이 구간별로 3단계까지, 4단계는 2회차·5단계는 3회차·6단계는 4회차부터. 3단계부터 특성, 5단계부터 특성 2개 확정. 특성 강도는 I(3단계)·II(4~5단계)·III(6단계)이고 설명은 `WeaponTrait`의 수치 표에서 만든다. 5·6단계는 재질이 4단계와 같아 이름 색(빨강·분홍)으로 구분.
- 근접 태세(`WeaponArsenal.MELEE_*`): 검·도끼·삼지창을 든 사람은 받는 피해 ×0.8(`Stats` 출처 `shop:melee_stance`, 무기를 바꿀 때 갱신), 근접 적중 피해 +15%, 근접 적중 피해의 3% 회복(초당 1 상한, 파워업 흡혈과는 별도). 원거리만 쓰려는 경향을 막으려는 것.
- 낙하와 돌풍: 던전 안의 플레이어는 낙하 피해를 받지 않는다(월드 게임 규칙 `FALL_DAMAGE`, 몹은 그대로 받는다). 바람 탄(돌풍 정령·회오리 술사·작은 회오리)의 폭발은 플레이어를 옆으로만 밀고 위로 띄우지 않는다(`DungeonManager.onGust`). 바닐라는 발밑에서 터뜨려 빗나가도 천장까지 띄운다. 회오리 술사의 기둥과 빨아들이기 폭발도 살짝만 띄운다(`BossGaleCaster.LIFT`).
- 배고픔: 던전 안에서는 허기가 줄지 않고(입장 때 가득), 포만으로 인한 자연 체력 재생은 없다. 회복은 `api.heal`과 물약·재생 효과로만.
- 사망: 혼자면 판이 끝난다. 파티에서는 쓰러져 파티원 시점으로 관전(Shift로 전환)하고, 되살림 등불로 되살아나거나 층 보스를 잡는 즉시 보스 방 입구에서 되살아난다(체력 가득, 보상 제단도 쓸 수 있다). 서 있는 사람이 없으면 판이 끝난다.
- 수치 표는 모두 코드에 있다: 보스 `BossZone`·`BossType`, 몹 `MobKind`·`MobAffix`·`MobPlanner`, 파워업 `PowerType`·`PowerRoller`, 소모품·유물·가호 `ConsumableType`·`RelicType`·`BoonType`, 보물 방 `TreasureKind`, 무기 `WeaponFamily`·`WeaponTrait`, 비밀 방 `SecretKind`·`FateCard`. 보스를 추가하려면 `BossFight`를 상속한 클래스 하나와 `BossType` 한 줄(방법은 `BossFight` Javadoc).
- 아직 없는 것: 비밀 방 4종(뼈 주사위, 갇힌 동료, 검은 계약, 수수께끼 방), 숨은 레버 입구, 상인 털기. 판 상태는 서버 재시작을 넘기지 않는다.
- 방 모양(층 테마): 층마다 그 층 보스의 테마로 모든 방을 짓는다. 보스는 층을 배치할 때 정해지고(`BossModule.Handler.plan`), `BossRoster.theme(room)`이 준 `FloorTheme`을 층의 모든 `Room.theme`에 넣는다. 테마는 보스마다 클래스 하나(`Theme<보스>`, 14개): 벽·문틀·바닥·천장, 보스 방용 벽·바닥·천장, 숨은 문·받침 블록, 매대, 엄폐물(`pillar`·`low`), 장식(`dress`). 새 보스에는 테마도 있어야 한다(`FloorTheme.of`). 방이 보스에 가까울수록 흔적이 짙다(`ThemeRoom.k`, 값은 `RoomBuilder.closeness`).
  - 그리기와 짓기가 나뉘어 있다. `ThemeKit.build`가 서버를 건드리지 않고 `ThemeRoom`(블록 상태 문자열 21×9×21)에 그리고, `RoomBuilder`가 블록으로 바꿔 놓는다. 방마다 문 위치가 다르므로 네 방향으로 돌려 그려 보고 문 때문에 잃는 장식이 가장 적은 방향을 쓴다(`Room.turn`). 방 좌표로 무언가를 놓을 때는 `room.at(x, y, z)`를 쓸 것. 문 앞, 시작 자리, 보물 받침 줄, 비밀 방 가운데, 상인 앞은 비워 둔다(`ThemeKit.clear`). 상점 매대는 늘 그림의 북쪽 벽에 있어서 상점은 문이 4개일 수 없다(`FloorPlan.besides`).
  - **보스 방은 비워 둔다.** 벽·바닥·천장만 테마이고, 빛이 없는 온전한 블록만 쓴다. 모드의 등장 장면이 그런 블록만 바꿀 수 있기 때문이다(조명은 그대로 남는다).
  - 블록이 아닌 장식(꽂힌 검, 화살, 이빨, 찢어진 천, 흐르는 점액, 큰 깃발, 벽에 건 물건, 얼음 속 몹)은 `ThemeProps`가 디스플레이 엔티티로 만들고 `Room.entities`에 넣는다. 문자열 형식은 그 Javadoc에 있다.
  - 방은 블록 업데이트 없이 짓고 고친다. 받침 없이 떠 있는 장식이 있으므로 `setType`·`setBlockData`에는 `false`를 넘길 것. `CoreDecor`가 장식의 불·용암·마그마 피해와 흐름·번짐·낙하·스컬크 반응을 막는다. 어두운 바닥은 `RoomBuilder.light`가 보이지 않는 `light` 블록으로 밝힌다(`FLOOR_LIGHT`).
  - 연습방은 테마가 없는 단순한 방이다. 방 템플릿 기능(`/던전 템플릿`, 작업 방)은 없앴다. 예전에 저장한 `plugins/util/dungeon/templates/` 파일은 읽지도 지우지도 않는다.
- 전용 인벤토리: 입장 때 야생 인벤토리·경험치·체력·위치를 `plugins/util/dungeon/saved/<uuid>.yml`에 저장하고 비운다. 퇴장·사망·포기 때 복원하고, 접속 시 파일이 남아 있으면(접속 종료·서버 중단) 그때 복원한다. 치명타는 죽기 전에 가로채 실패 처리한다.
- 파티 인원이 줄면(접속 종료·포기·혼자 남는 사망 등으로 판에서 나가면) `run.partySize`를 남은 인원으로 낮춰 다음 방부터 그 기준으로 짓고, 진행 중인 보스는 체력·보호막·그로기 게이지·공격력을 비율대로(`BossFight.rescaleParty`), 진행 중인 전투 방은 아직 안 나온 웨이브의 몹 수를 줄인다(`MobPlanner.rescale`, 줄인 몫의 은화는 남은 몫으로). 이미 나온 몹은 그대로. 상점 회복 물약은 깊이와 상관없이 15은화 고정.
- 파티(`/던전 초대`·`수락`·`탈퇴`, 판 밖에서 꾸림): 파티장이 탈퇴하거나 접속을 끊으면 해산하지 않고 들어온 순서상 다음 사람이 파티장이 된다(`DungeonManager.leaveParty`, 옛 파티장이 보낸 초대는 무효). 한 명만 남으면 해산.
- 보상: 회차 클리어마다 일반 인장 6, 상위 인장 1(2회차부터 3, `DungeonManager.upperSeals`), 귀환의 깃털 2(개인별). 사망·포기는 끝낸 회차 보상을 지키고, 진행 중 회차는 보스를 잡은 층 수만큼 일반 인장을 받는다. 귀환할 때 `PlayerStore.give`로 지급.
- 연습방(`CorePractice`, `/던전 연습`, 관리자): 혼자 들어가는 판(`DungeonRun.practice`)으로, 문 없는 방 하나(`FloorPlan.practice`)이고 8번 칸 대신 연습 메뉴가 들어간다. 메뉴로 무기(종류·단계·특성 지정), 파워업, 소모품·유물, 은화를 받고 깊이·회차·파티 인원 기준을 바꾸며, 보스(기본·각성·강한·강한 각성)와 몹(엘리트·접두사 지정)을 부른다. 보스는 방을 잠깐 그 보스의 테마를 입힌 보스 방으로 바꿔 실제 보스전 코드로 싸우고(`Services.BossRoster.prepare`), 정리하면 원래 방으로 돌아오며(공허의 여왕은 부른 사람의 모드가 그릴 수 있어야 부를 수 있다), 몹은 `Services.MobSpawns.spawnKind`로 이번 판 수치대로 나온다(방이 기다리지 않음). 보상·출구 투표·던전 축복 소모가 없고, 치명타는 체력을 다시 채운다. 9번 칸으로 바로 나간다. 새 보스·몹·파워업·무기·소모품은 표(enum)에 넣으면 메뉴에 저절로 나온다.
- 전적 기록(`RecordModule`·`RecordStore`, 맨 마지막에 등록): 판·플레이어·보스전·파워업을 `plugins/util/dungeon.db`(SQLite, WAL, 단일 쓰기 스레드)에 쓴다. 전적 사이트 MCHDF/rogemdong_opgg(`rogem.mchdf.moe`)가 이 파일을 읽기 전용으로 읽는다. 스키마는 리소스 `dungeon/records-schema.sql`로, 사이트의 `src/main/resources/schema.sql`과 **글자 그대로 같아야 한다**(바꾸면 둘 다). 값 규칙은 사이트의 `docs/plugin-integration.md`. 나간 이유는 코어가 나가게 하는 곳에서 `exitAs`로 `PlayerState.exit`에 남긴다(새 퇴장 경로를 만들면 같이). 파워업은 `PowerModule`이 `Services.records.powerTaken`(출처는 픽의 key, 상점은 "shop")으로 알린다. 연습방은 기록하지 않는다. dungeon.db를 못 열면 기록만 꺼지고 던전은 돈다. 시작할 때 열린 채 남은 판은 `abandon`으로 닫는다.
- 수치는 설계 문서의 출발점이라 테스트하며 조정한다.

## 규칙·주의점

- 플레이어에게 보이는 문구는 한국어, 코드 주석·Javadoc·커밋 메시지는 영어.
- 채팅 서식은 Adventure/MiniMessage. **MiniMessage는 다른 태그의 인자 안에 있는 `<placeholder>`를 해석하지 않는다** → 태그 인자에 들어갈 값은 파싱 전에 문자열로 치환(예: 신화 타이틀의 `{phase}`).
- `<sprite>`(아이템 그림)과 `<head>`(플레이어 얼굴)은 26.3 클라이언트에서 리소스팩 없이 렌더링된다. 바닐라 아이템 이름은 번역 키로 보낸다.
- 조사(을/를)는 받침으로 직접 고른다(`GachaAnnouncer.josa`, `OreAlertListener`).
- 영구 데이터는 대부분 PDC(`mcutil:` 네임스페이스)에 저장. 상점은 SQLite, 오프라인에서도 써야 하는 플레이어 데이터는 `PlayerStore`(YAML).
- 던전 안(`Dungeons.inDungeon`)에서는 부적·/home·마지막 발자국·수호 정령이 동작하지 않는다. 새 아이템도 이를 따를 것.
- 아이템 상태(내구도, 담긴 경험치, 귀속)를 바꾼 뒤에는 `CustomItem.refreshLore`로 로어를 다시 만든다.
- 숨김 상태 관리자는 광맥·인챈트 알림 등 공지 대상에서 빠진다. 새 공지 기능도 이를 따를 것.
- 새 명령은 `plugin.yml`(설명·사용법은 한국어, 한국어 별칭, 권한 `mcutil.*`)과 `Util.onEnable` 양쪽에 등록.
- 커밋: `main`에 바로, 영어 명령형 제목 한 줄 + 무엇이 왜 바뀌었는지 설명하는 본문.
