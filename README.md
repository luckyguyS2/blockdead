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
