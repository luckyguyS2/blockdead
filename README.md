# blockdead

데바데 마크판. Paper 26.3 / Java 25 용 비대칭 생존 게임 플러그인입니다.

## 구성

| 파일 | 역할 |
| --- | --- |
| `blockdead-loader.jar` | 한 번 설치합니다. 업데이트와 오류 로그를 담당합니다. |
| `blockdead-game.jar` | 게임 내용입니다. 서버를 끄지 않고 교체됩니다. |

## 설치

1. [Releases](https://github.com/luckyguyS2/blockdead/releases/latest)에서 `blockdead-loader.jar` 를 받습니다.
2. 서버의 `plugins` 폴더에 넣고 서버를 켭니다.
3. 게임이나 서버 창에서 `bd update` 를 입력합니다. (게임에서는 `/bd update`)

## 명령어 (OP 전용)

| 명령어 | 하는 일 |
| --- | --- |
| `/bd` | 버튼 메뉴 |
| `/bd update` | 최신 버전 적용. 경기 중이면 끝난 뒤 적용 (`now` 로 즉시) |
| `/bd rollback` | 직전 버전으로 되돌리기 |
| `/bd reload` | `config.yml`, `messages.yml` 다시 읽기 |
| `/bd version` | 버전 확인 |
| `/bd errors` | 오류 목록 (`clear` 로 지우기) |
| `/bd error 번호` | 오류 내용과 복사 버튼 |
| `/bd report` | 최근 오류를 파일 하나로 저장 |
| `/bd debug on` | 상세 기록 켜기 |
| `/bd hello` | 동작 확인 |
| `/bd testerror` | 시험용 오류 (`task` 를 붙이면 예약 작업 오류) |

## 1단계 확인 순서

1. `/bd hello` 가 답하는지 확인합니다.
2. `/bd testerror` 를 입력하고 알림의 [복사] 를 눌러 붙여넣어 봅니다.
3. `plugins/BlockDead/messages.yml` 의 문구를 고치고 `/bd reload` 를 입력합니다.
4. 새 버전이 게시된 뒤 `/bd update`, `/bd rollback` 을 확인합니다.

GitHub 없이 적용하려면 `blockdead-game.jar` 를 `plugins/BlockDead/update/` 에 넣고 `/bd update` 를 입력합니다.

## 2단계: 한 판 해 보기

### 빠른 시작: 시험용 맵

빈 평지에서 `/bd arena demo` 를 입력하고 [여기에 짓기] 를 누르면, 서 있는 자리를 가운데로 61x61칸 맵이 지어지고 등록까지 끝납니다. 그 범위의 블록은 지워지니 빈 곳에서 하세요.

발전기는 화로, 갈고리는 검은 나무 기둥, 탈출구 레버는 동쪽과 서쪽 벽 철창 옆의 자석석입니다.

### 맵 등록 (OP, 직접 지은 맵)

1. `/bd arena create 맵이름` (영어 소문자)
2. 블록을 바라보고 `/bd arena add gen` 으로 발전기 위치를 등록합니다. 생존자 4명이면 5곳 이상, 넉넉하게 7곳 이상 권장
3. 같은 방법으로 `add hook` (갈고리), `add gate` (탈출구 레버)
4. 서 있는 자리에서 `add killer`, `add survivor` (시작 위치), `add lobby` (끝난 뒤 이동, 선택)
5. `/bd arena show` 로 확인하고, 잘못 넣으면 근처에서 `/bd arena remove`
6. `/bd check 맵이름`

### 경기

| 명령어 | 하는 일 |
| --- | --- |
| `/bd join`, `/bd leave` | 참가, 취소 (누구나) |
| `/bd start 맵이름` | 참가자 중 무작위 살인마로 시작 |
| `/bd start 맵이름 닉네임` | 살인마 지정 |
| `/bd start 맵이름 test` | 살인마 없이 혼자 시험 (발전기, 탈출구) |
| `/bd stop` | 경기 중단, 모두 원래 상태로 |

### 조작

| 행동 | 조작 |
| --- | --- |
| 발전기 수리, 탈출구 열기 | 블록에 우클릭 누르고 있기 |
| 치료, 일으키기, 구출 | 동료(또는 갈고리 블록)에 우클릭 누르고 있기 |
| 공격 | 살인마 좌클릭 |
| 업기 | 살인마가 쓰러진 생존자 우클릭 |
| 갈고리에 걸기 | 업은 채 갈고리 근처에서 아무 블록 우클릭 |
| 발전기 부수기 | 살인마가 발전기에 우클릭 1.8초 |
| 몸부림 | 업힌 생존자가 웅크리기 25번 |

수치는 `plugins/BlockDead/game.yml` 에서 고치고 `/bd reload` 합니다.
