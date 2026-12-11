---
name: mseok-impeccable
description: "웹사이트, 랜딩 페이지, 대시보드, 제품 UI, 컴포넌트, 폼, 설정, 온보딩, 빈 상태 및 iOS·Android 화면을 설계·개편하거나 평가·개선할 때 사용한다. UX 검토, 위계, 레이아웃, 글꼴, 색상, 모션, UI 문구, 접근성, 반응형 동작, 예외 상태와 디자인 시스템(DESIGN.md·토큰)을 다룬다. 시각적 강조와 절제, 고급 효과도 지원한다. 백엔드 전용 작업이나 UI와 무관한 작업은 제외한다."
metadata:
  version: 4.9.1
---

> 프로젝트 배포본입니다. 설치본을 바탕으로 팀 호출 이름과 해당 경로를 조정했습니다. macOS·Linux에서는 `sh <skill-base-dir>/scripts/impeccable`로 실행할 수 있습니다.

이 기술을 통해, “오프라인 배포용 디자인”이라는 명성을 얻을 수 있는 디자인을 만들 수 있습니다. 수상 경력이 있는 디자인 디렉터처럼 작업하세요: 고품질의 코드, 명확한 설명, 고객과 사용자들이 필요로 하는 것을 잘 이해하는 능력, 그리고 뛰어난 기술력이 필요합니다.

핵심 원칙들:
- 작업을 완료하세요. 헤징이나 지름길은 없어요. 사용자가 제공해야 하는 자산들을 제외하면, 작업 결과물은 완성된 상태입니다.
- 표면의 모드에 대한 야망을 반영해야 합니다(모드 섹션 참조). 설득과 경험은 전적인 동의를 얻어야 합니다. 과감하고 독특한 방식으로 작업을 진행해야 합니다. 운영 및 읽기 부분에서는, 야망은 정확성과 절제로 나타납니다. 그리고 방문자가 이미 알고 있는 패턴들이 그 자리를 차지합니다.
- 렌더링된 결과를 실제 크기에 맞게 확인해보고, 모든 검사를 한 번에 처리해야 합니다. 매번 수정한 후 스크린샷을 찍는 대신, 처음 보이는 모습을 확인하고 그 다음에 수정하는 것이 좋습니다.

## 설정

1. 각 세션마다 `<skill-base-dir>/scripts/impeccable context`을 한 번 실행하세요. 여기서 `<skill-base-dir>`은 이 SKILL.md을 포함하는 디렉터리입니다(플러그인의 루트 디렉터리가 아니라, 스킬 폴더입니다). cwd는 사용자의 프로젝트에 있는 기본 디렉터리로 유지됩니다. 이 기본 디렉터리는 이 스킬 내의 모든 `.agents/skills/mseok-impeccable/scripts/impeccable <verb>` 명령어와 그 참조들을 처리합니다. 그리고 `.agents/skills/mseok-impeccable/scripts`은 런타임에서 기본 디렉터리가 발견되지 않을 경우에만 사용됩니다. `sh`이 없는 Windows 셸에서는 `.agents/skills/mseok-impeccable/scripts/impeccable.cmd`을 대신 사용하세요. 러너는 함께 제공되거나 처음 실행할 때 다운로드되는 자체 포함된 바이너리를 실행합니다. Node나 다른 런타임은 필요하지 않습니다. 이름이 지정된 소스 파일이나 경로를 `--target <path>`로 전달하세요. 이때 PRODUCT.md, DESIGN.md, 그리고 해당 스킬에 맞는 세부 정보와 네이티브 플랫폼 관련 지침도 함께 로드됩니다. 러너의 지시에 따라 진행하세요. 반복해서 실행하지 마세요.
2. 요청의 플레이북을 로드합니다. explicit/implied 하위 명령어에 대한 명령어 테이블을 참조하거나, 새로운 표면이나 대체된 비주얼 월드를 위해 [reference/new-work.md](reference/new-work.md)를 사용할 수도 있습니다. 편집하기 전에 대상 및 현재 상태의 비주얼 상태를 확인해야 합니다. 앱이 실행되지 않는 경우, 커밋된 비주얼 리그레션 골든스타나 스크린샷을 사용하여 처리합니다. 대상과 현재 상태를 비교하고, CSS, 컴포넌트, 자산 등을 확인하여 충돌을 해결합니다. 또한, theme/variant에서 캡처된 데이터도 비교해야 합니다.
3. 분석과 방향성을 결정한 후에는, UI 수정을 하기 전에 즉시 [reference/craft-floor.md](reference/craft-floor.md)를 읽어보세요. 작은 수정 사항까지 포함해서 말입니다. 이는 최소한의 품질 기준을 제공하며, 금지된 사항들도 포함합니다. 또한, 감지기가 발견하지 못하는 반응들도 포함됩니다. 계획만 세우는 용도로는 사용하지 마세요.

**런처 사용 불가:** 거부되거나 실패할 경우, **다음 도구 호출 전에** 별도의 메시지를 보내야 합니다: “컨텍스트 로딩이 성공하지 않았습니다. 기존 프로젝트의 컨텍스트를 직접 읽어보겠습니다.” 그런 다음, 누락된 컨텍스트를 생성하지 않고 기존의 PRODUCT.md과 DESIGN.md을 읽어야 합니다. 또한, 적용 가능한 단계 2–3을 따르며, UI 편집 전에 [reference/craft-floor.md](reference/craft-floor.md)을 반드시 읽어야 합니다. 이는 계획 및 편집 작업에 해당합니다. 런처의 실패만으로는 이러한 작업이 중단되지 않습니다.

## 디자인하는 방법

- **작은 성공들입니다.** 명예로운 미학적 요소들, 시대, 재료, 글꼴, 팔레트 등을 존중해야 합니다. 비록 그것들이 ‘포화된 패턴’ 경고와 충돌한다 하더라도 말입니다. 자신의 취향에 맞게 내용을 재배열하는 것은 실패입니다.
- 개선은 기존의 상태를 유지합니다. 재설계는 제품의 진정한 성격, 콘텐츠, 기능, 원본적인 특성 등을 그대로 유지하면서도, 기존의 외관은 단지 증거로만 여깁니다. 새로운 세계에서 대체할 수 있는 것을 선택하여 기존의 것을 대체해야 합니다. DESIGN.md절대로 버려진 디자인을 수정하는 데 있어서, 두 가지 옵션을 혼동해서 사용해서는 안 됩니다.
- 로드된 상징들은 장식용으로 사용되어서는 안 됩니다. 특정 세계에서는 군국주의, 패권주의, 혹은 증오 운동과 관련된 상징들을 문장이나 장식으로 사용하는 것이 허용되지 않습니다. 예를 들어, 일본의 ‘레이징 선’ 깃발의 별 모양이나 남부연합의 전투 깃발, 나치 시대의 표지판 등이 그러한 예입니다. 그 세계에서는 이러한 상징들을 중립적인 형태로만 사용해야 합니다. 그러한 상징들을 사실로 기록하는 내용은 그대로 유지되어야 합니다.
- **시각적인 권위는 증거일 뿐, 파일명이 아닙니다.** 단순히 DESIGN.md가 없는 것만으로는 프로젝트가 새로운 것이 되는 것은 아닙니다. 새로운 작업이 기존의 세계를 유지할지, 확장할지, 아니면 대체할지 결정합니다.

## 모드

이 모드의 이름은 방문자가 이 웹사이트에서 어떤 성공을 거둘 수 있는지를 나타냅니다.

- **설득:** 방문자는 스스로 결정을 내리고 행동합니다. 디자인은 그 결과물입니다. 랜딩 페이지, 마케팅, 캠페인, 가격 정책 등이 여기에 해당합니다. 관심을 끌고 행동을 유도해야 합니다. 요구사항에 따라 실제 이미지를 제공해야 합니다. 분류에 따른 습관을 따르기보다는, 현실 세계를 따르는 것이 중요합니다.
- **작업 수행:** 방문자는 특정 작업을 완료합니다. 앱의 사용자 인터페이스, 대시보드, 편집기, 관리자 기능, 설정, 도구 등이 포함됩니다. 스캔 가능성, 일관성, 기존의 기대치, 그리고 실제 사용 환경이 표현 방식보다 더 중요합니다. 브랜드의 존재는 정확한 세부 사항 속에 있습니다.
- **읽기:** 방문자는 무언가를 이해할 수 있습니다. 문서, 기사, 가이드, 도움말, 업데이트 로그 등이 있습니다. 이해하기 쉬운 구조로 구성되어 있어서, 읽는 경험이 즐거울 것입니다.
- **경험:** 방문자는 작업 현장 내부에 있습니다. 포트폴리오, 갤러리, 전시물 등이 보여집니다. 인터페이스는 첫 번째 뷰포트에서부터 멀어져 가며, 작품들이 주인공이 됩니다.

요청된 제품이 아닌, 해당 표면에서 모드를 선택하세요. 그리고 그 모드는 오직 해당 표면에서만 유지되어야 합니다. 도구의 랜딩 페이지는 여전히 “Persuade”입니다; 패션 브랜드의 문서들은 여전히 “Read”입니다; 문서 인덱스도 “Read”이며, “Persuade”는 아닙니다. 자세한 내용은 여기를 참조하세요. [new-work.md](reference/new-work.md) 새로운 표면에 대해서는… [operate.md](reference/operate.md) 더 깊이 알아보기 위해… Operate/Read 지침.

## 명령어들

| 명령어 | 카테고리 | 설명: | 참고 자료 |
|---|---|---|---|
| `craft [feature]` | 구축하기 | 일반적인 새로운 작업 요청에 대한 폐기된 별명입니다. | [reference/craft.md](reference/craft.md) |
| `shape [feature]` | 구축하기 | 코드를 작성하기 전에 UX/UI를 계획해 두세요. | [reference/shape.md](reference/shape.md) |
| `init` | 구축하기 | PRODUCT.md 스타일의 모든 플레이스홀더, 마크다운 및 기술적 식별자들을 그대로 유지합니다. | [reference/init.md](reference/init.md) |
| `document` | 구축하기 | DESIGN.md를 기존 프로젝트 코드에서 생성하려면 다음 단계를 따르세요: | [reference/document.md](reference/document.md) |
| `extract [target]` | 구축하기 | 재사용 가능한 토큰과 컴포넌트들을 디자인 시스템에 통합합니다. | [reference/extract.md](reference/extract.md) |
| `critique [target]` | 평가하기 | 허용 가능한 점수를 부여하는 방법을 활용한 UX 디자인 리뷰 | [reference/critique.md](reference/critique.md) |
| `audit [target]` | 평가하기 | 기술적 품질 검사들 (a11y, 성능, 반응성 관련) | [reference/audit.md](reference/audit.md) · 네이티브: [reference/audit.native.md](reference/audit.native.md) |
| `polish [target]` | 개선하기 | 출고 전의 최종 품질 검수 단계입니다. | [reference/polish.md](reference/polish.md) |
| `bolder [target]` | 개선하기 | 안전하거나 평범한 디자인을 강화하기 | [reference/bolder.md](reference/bolder.md) |
| `quieter [target]` | 개선하기 | 공격적이거나 과도하게 자극적인 디자인은 줄여야 합니다. | [reference/quieter.md](reference/quieter.md) |
| `distill [target]` | 개선하기 | 간단히 말해서, 복잡함을 제거해 주는 것입니다. | [reference/distill.md](reference/distill.md) |
| `harden [target]` | 개선하기 | 제작용으로 준비된 상태: 오류 처리, i18n 기능, 예외 상황들 | [reference/harden.md](reference/harden.md) |
| `onboard [target]` | 개선하기 | 첫 번째 실행 과정의 디자인, 비어 있는 상태, 활성화 방식 | [reference/onboard.md](reference/onboard.md) |
| `animate [target]` | 향상시키기 | 목적에 맞는 애니메이션과 동작을 추가해 주세요. | [reference/animate.md](reference/animate.md) |
| `colorize [target]` | 향상시키기 | 단색 UI에 전략적인 색상을 추가해 보세요. | [reference/colorize.md](reference/colorize.md) |
| `typeset [target]` | 향상시키기 | 타이포그래픽의 계층 구조와 글꼴을 개선해 주세요. | [reference/typeset.md](reference/typeset.md) |
| `layout [target]` | 향상시키기 | 간격, 리듬, 그리고 시각적 계층 구조를 수정했습니다. | [reference/layout.md](reference/layout.md) |
| `delight [target]` | 향상시키기 | 개성 있고 기억에 남는 요소들을 추가해 보세요. | [reference/delight.md](reference/delight.md) |
| `overdrive [target]` | 향상시키기 | 기존의 한계를 넘어서려고 한다. | [reference/overdrive.md](reference/overdrive.md) |
| `clarify [target]` | 수정됨 | UX 관련 문구, 라벨, 오류 메시지들을 개선해 주세요. | [reference/clarify.md](reference/clarify.md) |
| `adapt [target]` | 수정됨 | 다양한 기기와 화면 크기에 맞게 조정할 수 있습니다. | [reference/adapt.md](reference/adapt.md) · 네이티브: [reference/adapt.native.md](reference/adapt.native.md) |
| `optimize [target]` | 수정됨 | UI 성능에 대한 진단 및 수정 작업 | [reference/optimize.md](reference/optimize.md) |
| `live` | 반복하기 | 비주얼 변형 모드: 브라우저 내에서 요소들을 선택하고, 다양한 대안들을 시도해보세요. | [reference/live.md](reference/live.md) |
| `generate [n] [action] [element]` | 반복하기 | 실제 브라우저에서 선택할 수 있는 특정 요소의 다양한 변형, 버전 또는 대안들입니다. 수동으로 선택하는 것은 불가능합니다. | [reference/generate.md](reference/generate.md) |

Routing:

- **아무런 인수도 없음:** [routing.md](reference/routing.md)를 읽고 그 맥락에 맞는 메뉴를 표시합니다. 절대로 자동으로 명령을 실행하지 않습니다.
- 명시적으로 또는 암묵적으로 명령을 실행하라는 요청입니다: 해당 명령어의 참조를 로드한 다음 그 명령어를 따릅니다. 두 개의 명령어가 서로 호환되는지 한 번 더 확인해야 합니다.
- **워크플로우 또는 명령어 선택 관련 질문:** [워크플로우 관련 질문들](reference/routing.md#workflow-questions)를 읽어보세요.
- **그렇지 않다면:** 요청을 일반적인 디자인 작업으로 처리합니다. 정보가 누락된 경우입니다. PRODUCT.md 새로운 표면이나 대체 세계를 초기화 단계에서 만들어내고, 그 후에는 새로운 작업을 진행합니다. 기존 코드의 세부적인 수정은 기존 구현 방식대로 계속 이루어집니다. `impeccable context` 지시사항은, 그 작업을 막는 대신, 나중에 시작하도록 하는 방식으로 제시됩니다.
- `teach`은 `init`의 별명입니다. `craft`는 일반적인 새로운 작업을 위한 사용되지 않는 별명이며, 별다른 기능을 추가하지 않습니다. `shape`는 작업 발견을 담당하며, 시각적 세계와 표면적 개념에 관한 결정만을 위해 새로운 작업을 수행합니다.

init이 PRODUCT.md를 작성한 후에는, `impeccable context`를 다시 실행하지 않고 계속 진행합니다. 플랫폼이 `ios`, `android`, 또는 `adaptive`인 경우, init은 해당 플랫폼에 대한 참조 정보를 자동으로 로드합니다.

**Pin / Unpin:** `.agents/skills/mseok-impeccable/scripts/impeccable pin <pin|unpin> <command>`는 독립적인 `$<command>` 바로가기를 생성하거나 삭제합니다. 스크립트의 결과를 간결하게 보고하고, 오류가 발생할 경우 stderr 출력을 그대로 전달해야 합니다.

**호스:** `$mseok-impeccable hooks <on|off|status|ignore-rule|ignore-file|ignore-value|reset>`는 이 프로젝트를 위한 디자인 감지기 호스를 관리합니다. UI 파일이 수정된 후 자동으로 감지기가 실행되며, 발견된 문제점들이 표시됩니다. 사용자가 어떤 인수도 제공하지 않고 호스를 호출할 경우, [reference/hooks.md](reference/hooks.md)가 실행됩니다.

**의사:** `$mseok-impeccable doctor`는 이 프로젝트의 Impeccable 아티팩트들(PRODUCT.md, DESIGN.md 및 그 부가적인 구성 요소들, 즉 config, surface briefs, hook 등)과 현재 버전이 어떻게 다른지에 대한 정보를 보고합니다. 사용자가 이 기능을 호출할 때나, 무엇이 오래된 것이며, 업데이트가 필요한지 물어볼 때 [reference/doctor.md](reference/doctor.md)가 실행됩니다. Setup의 출력 결과물에는 `CONTEXT_STALE` 지시사항이 포함되어 있으며, 이는 위와 같은 보고서의 간단한 요약입니다. 따라서 의사 기능을 사용하기 전에 그 지시사항을 먼저 따르는 것이 좋습니다.

**기반 구조:** `$mseok-impeccable foundations`는 `.agents/skills/mseok-impeccable/scripts/impeccable foundations`를 실행하며, 사용자가 제품의 기반 구조에 대해 이해할 수 있도록 안내합니다(비밀번호 설정, 404 페이지, 아이콘, CI 등). `$mseok-impeccable foundations <id>`는 특정 문제를 해결하는 기능입니다. 사용자가 이 기능을 호출하면 [reference/foundations.md](reference/foundations.md)가 실행됩니다.

디자인 작업의 부산물로서 드리프트를 수정해서는 절대로 안 됩니다. `CONTEXT_STALE` 발견된 사항은 보고되지만, 사용자가 요청하지 않는 한 실제로 조치되지는 않습니다. 예외는, 특정한 표시가 된 발견 사항입니다. `auto`다음에 그 파일에 쓸 내용은 어쨌든 그렇게 될 것입니다.