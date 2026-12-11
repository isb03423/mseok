# AI 개발 스킬

스킬을 선택할 때 관련 규칙 ID와 사용 조건을 확인한다. 권장·선택 스킬은 작업에 적용되는 경우 사용한다. 스킬을 쓸 수 없는 경우 같은 검증을 직접 수행한다. 린트, 빌드, 테스트 등의 실행 결과를 확인한다.

| Notion 스킬 | 프로젝트 호출 이름 | 사용 조건 |
| --- | --- | --- |
| `ponytail` | `mseok-ponytail` | COM-01, AI-01/03/09. 기능 구현·수정·리팩터링 및 추론·전처리·Python 변경 |
| `ponytail-review` | `mseok-ponytail-review` | COM-05, BE-15/22, AI-03/04/12/17. 관련 호출부·회귀·실패 경로 및 CPU 동시성·테스트 검토 |
| `read-docs` | `mseok-read-docs` | COM-02/09, AI-01/03/06/10. 의존성·FastAPI API·CPU 실행 환경의 버전별 공식 문서 검증 |
| `project-blueprint` | `mseok-project-blueprint` | 기존 구조 분석과 온보딩 설명이 필요할 때 선택 |
| `skill-creator` | `mseok-skill-creator` | 프로젝트 전용 스킬을 만들거나 갱신할 때 선택 |
| `modern-web-guidance` | `mseok-modern-web-guidance` | FE-02/04/12. 폼, 대화상자, 키보드 및 브라우저 API 변경 |
| `frontend-design` | `mseok-frontend-design` | FE-01/04. 신규 화면과 관제 화면의 주요 정보 구조 변경 |
| `impeccable` | `mseok-impeccable` | 기존 UI 품질을 검토하거나 개선할 때 선택 |
| `database-seeding` | `mseok-database-seeding` | BE-02/03/05. 개발·테스트 환경의 합성 데이터 생성 |

Codex는 `.agents/skills/<이름>/SKILL.md`를 로드한다. Claude Code는 `.claude/skills/<이름>/SKILL.md`에서 같은 본문을 참조한다. Codex에서는 `$mseok-ponytail-review`, Claude Code에서는 `/mseok-ponytail-review`처럼 호출할 수 있다. `mseok-` 접두어는 개인 설치본과 호출 이름이 겹치는 것을 방지한다.

공통 스킬은 각 개발 영역에 포함된다. 화면 스킬은 프론트엔드에, 데이터 시드 스킬은 백엔드에 배치한다. 영역 밖의 작업을 함께 하는 경우 통합 저장소 루트에서 시작한다. [Notion 코딩 규칙](https://app.notion.com/p/431aa546994681e99ea1e71b26089190)
