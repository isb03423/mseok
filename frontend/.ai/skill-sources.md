# 프로젝트 스킬 출처와 실행 조건

저장소에 포함된 스킬 파일이 팀 버전이다. 가져온 스킬은 프로젝트 호출 이름과 필요한 경로를 맞췄다. `read-docs`와 `project-blueprint`는 팀용 절차로 구현했다. Codex와 Claude Code가 동일한 본문을 읽으며 개인 플러그인 설정을 요구하지 않는다.

| 스킬 | 출처 | 실행 조건 |
| --- | --- | --- |
| `mseok-ponytail`, `mseok-ponytail-review` | [Ponytail 5.3.3](https://github.com/DietrichGebert/ponytail/tree/14f133a35df6c6e629faaec19135c0aa79d05665) | Markdown 스킬과 MIT 라이선스 포함 |
| `mseok-read-docs` | [Notion COM-02/09, AI-01/03](https://app.notion.com/p/431aa546994681e99ea1e71b26089190) | 공식 문서 접근이 필요하다. 사용 가능한 공식 문서 검색 도구 또는 브라우저를 활용한다. |
| `mseok-project-blueprint` | [Project Blueprint 참고](https://github.com/Tarsry/project-blueprint-skill) | 저장소 자료를 읽어 구조와 진입점을 문서화한다. |
| `mseok-skill-creator` | [OpenAI Agent Skills](https://learn.chatgpt.com/docs/build-skills) | 보조 스크립트를 실행하려면 Python 3와 PyYAML이 필요하다. |
| `mseok-modern-web-guidance` | [GoogleChrome Modern Web Guidance](https://github.com/GoogleChrome/modern-web-guidance/tree/4dd968349e54ca45a05dd5c818fb035c9054b022) | 검색 CLI는 Node.js와 npm이 필요하다. `modern-web-guidance@1.0.0`로 실행한다. |
| `mseok-frontend-design` | [Anthropic Frontend Design](https://github.com/anthropics/skills/tree/e4bb5d960d87126ff3b3a8af1a104b7db67560ba/skills/frontend-design) | Markdown 디자인 지침과 Apache-2.0 라이선스 포함 |
| `mseok-impeccable` | [Impeccable Skill 4.9.1](https://github.com/pbakaus/impeccable/releases/tag/skill-v4.9.1) | 러너가 필요한 작업은 OS용 엔진 다운로드가 필요할 수 있다. 브라우저 검사에는 로컬 브라우저나 지원되는 브라우저 도구가 필요하다. |
| `mseok-database-seeding` | [AI Agent Skills Community](https://github.com/seb1n/awesome-ai-agent-skills/tree/75865a5d037a4cdaa7f409a4ec14ab9b0292920b/database/database-seeding) | 개발·테스트 DB와 프로젝트의 기존 도구를 사용한다. Faker 등 예시 의존성은 사용할 때만 추가한다. |

외부 도구가 없는 세션에서는 관련 규칙의 확인 항목을 수동으로 검증하고, 실행하지 못한 항목을 기록한다.
