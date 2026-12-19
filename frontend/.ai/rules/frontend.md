# 프론트엔드 코딩 규칙

현재 경로는 `mseok-frontend/`이며 통합 저장소에서는 `frontend/`에 해당한다. `package.json`, `package-lock.json`, Vite·UnoCSS·ESLint·Prettier·Stylelint 설정을 확인한다. 현재 `npm run lint`는 자동 수정도 실행한다. 스타일 검사만 실행하려면 `npm run lint:style`을 사용한다. 단위 테스트는 `npm run test:unit -- --run`, 빌드는 `npm run build`로 실행한다. FE-10의 포맷 후보와 기존 설정이 다르면 작업 범위 안에서 차이를 표시하고, 전체 포맷 변경은 별도 변경으로 다룬다. Kakao Maps 연동과 Playwright 도입은 보류 상태다.

[Notion 코딩 규칙](https://app.notion.com/p/431aa546994681e99ea1e71b26089190?pvs=204)

### FE-01 화면과 데이터 요청의 책임 · 권장 후보

페이지는 화면 흐름을 조합하고, 반복되는 표시와 상호작용에는 기존 공통 컴포넌트를 사용한다. 서버 호출은 저장소의 기존 API 모듈에 둔다. 화면에서만 쓰는 상태는 해당 화면에서 관리하고 여러 화면에서 공유할 이유가 있을 때 공용 상태를 사용한다.

**스킬 활용 (권장)** — 새 화면을 설계하거나 관제 화면 정보 구조를 크게 변경할 때 `frontend-design`을 활용하고 공통 컴포넌트 및 실제 사용 흐름을 확인한다.

**확인** — 같은 목적의 공통 컴포넌트나 API 호출이 중복됐는지 확인한다.

### FE-02 조회와 저장 상태 · 필수 후보

조회 화면은 로딩, 빈 결과, 조회 오류, 정상 상태를 구분한다. 저장 요청이 진행되는 동안 같은 폼의 반복 제출을 막고, 실패 시 오류와 다음 행동을 안내한다. 서버가 반환한 필드 오류를 가능한 경우 해당 입력 옆에 표시한다.

**스킬 활용 (권장)** — 폼 검증, 대화상자 및 브라우저 동작을 변경할 때 `modern-web-guidance`를 활용하여 정상·오류 상태와 웹 표준을 확인한다.

**확인** — 네트워크 지연·실패 및 데이터가 없는 상태에서 화면을 확인한다. 저장 버튼을 연속으로 눌렀을 때 중복 요청이 전송되는지 확인한다.

### FE-03 번호판 수동 입력과 정정 · 필수 후보

거점소독시설에서 자동 인식이 실패하거나 번호가 틀린 경우 담당자가 소독필증 작성란에서 번호를 입력하거나 고칠 수 있게 한다. 최종 입력값으로 차량 등록 정보 재확인을 요청하고 그 결과를 표시한다. 정정 이후에는 이전 번호의 조회 결과를 현재 번호에 표시하지 않도록 한다.

**확인** — 인식 성공, 인식 실패 후 수동 입력, 오인식 정정 후 등록 정보 재확인 흐름을 확인한다. 두 조회 응답의 도착 순서가 뒤바뀌는 경우도 확인한다. 요구사항 정의서의 번호판 수동 입력·정정 항목을 반영했다.

### FE-04 권한별 화면과 접근성 · 필수 후보

로그인 사용자의 권한과 시설 범위에 맞춰 메뉴와 작업 버튼을 표시한다. 접근 거절은 공통 오류 화면이나 메시지로 처리한다. 입력에는 연결된 레이블을 제공하고, 핵심 상태는 색상과 함께 텍스트로 표시한다. 주요 작업은 키보드로도 완료할 수 있게 한다.

**스킬 활용 (권장)** — 키보드 조작, 초점 이동 및 접근성 관련 변경 시 `modern-web-guidance`를 활용한다. 기존 UI 품질 진단에는 `impeccable`을 선택적으로 활용한다.

**확인** — 통합관제 담당자, 거점소독시설 관리자, 운전자 화면의 권한별 동작과 주요 폼의 키보드 조작을 확인한다. 실제 권한 판정은 백엔드 규칙 BE-02를 따른다.

### FE-05 방역·인식 상태 표시 · 필수 후보

화면에 표시할 방역 상태와 문구는 서버 계약에 맞춘다. 조회 오류, 인식 결과 없음, 수동 확인 필요 상태는 각각의 화면 상태로 처리한다. 조회 테이블과 상세 화면은 같은 용어, 날짜 형식, 차량번호 표시 기준을 사용한다.

**확인** — 각 응답 상태를 받은 화면의 문구와 다음 행동이 명세와 일치하는지 점검한다.

### FE-06 알림 메시지 유형과 사용 기준 · 필수 후보

사용자에게 전달하는 메시지는 중요도, 사용자 확인 필요 여부, 작업 흐름 중단 여부에 따라 적절한 유형을 사용한다. 단순한 작업 결과에는 확인창을 사용하지 않으며, 사용자의 명시적인 확인이나 판단이 필요한 경우에 대화상자(Dialog)를 사용한다.

| 유형 | 사용 기준 | 적용 예시 |
| --- | --- | --- |
| Alert Dialog (경고창) | 사용자가 반드시 확인해야 하는 메시지 | 세션 만료, 작업 진행 불가 |
| Confirm Dialog (확인창) | 작업 실행 여부를 결정해야 하는 경우 | 삭제, 승인, 반려, 미저장 화면 이탈 |
| Toast (토스트) | 단순한 작업 결과 및 안내 | 등록 완료, 저장 완료 |
| Inline Message (인라인 메시지) | 특정 입력값 또는 화면 영역에 대한 안내 | 필수값 누락, 입력 형식 오류 |
| Notification (이벤트 알림) | 현재 작업과 별개로 발생한 이벤트 | 미등록 차량 감지, 신규 승인 요청 |
| Banner (배너) | 지속적인 상태 안내 | 시스템 점검, 장비 연결 장애 |

반복적으로 발생하는 관제 이벤트는 Notification과 알림 목록을 통해 전달하며, 즉각적인 대응이 필요한 경우에만 대화상자를 사용한다. 반드시 확인해야 하는 알림은 자동으로 닫히지 않도록 한다.

**확인** — 메시지의 중요도와 사용자 대응 필요 여부에 따라 적절한 유형을 사용하는지 확인한다. 단순 작업 결과에 불필요한 확인창이 표시되거나 중요 메시지가 자동으로 사라지는지 점검한다.

### FE-07 알림 메시지 문구와 표시 방식 · 필수 후보

메시지는 사용자가 작업 결과, 확인 가능한 오류 원인 및 다음 행동을 이해할 수 있도록 작성한다. 동일한 상황에서는 일관된 문구와 표시 방식을 사용하며, 내부 서버 오류 코드, SQL 오류, Stack Trace 등 내부 시스템 정보를 그대로 노출하지 않는다.

확인창의 버튼은 실행할 행동을 명확하게 표시하고, 복구할 수 없는 작업은 실행 대상과 실행 결과를 함께 안내한다.

| 구분 | 지양 | 권장 |
| --- | --- | --- |
| 저장 완료 | 성공 | 저장되었습니다. |
| 삭제 확인 | 삭제하시겠습니까? | 선택한 차량 정보 3건을 삭제하시겠습니까? 삭제된 정보는 복구할 수 없습니다. |
| 삭제 버튼 | 예 / 아니오 | 삭제 / 취소 |
| 승인 버튼 | 확인 / 취소 | 승인 / 취소 |
| 입력 오류 | 잘못된 입력입니다. | 차량번호 형식에 맞게 입력해 주세요. |
| 조회 오류 | Error 500 | 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요. |
| 접근 오류 | Forbidden | 해당 기능을 사용할 권한이 없습니다. |

**메시지 상태 구분**

| 상태 | 색상 계열 | 아이콘 예시 | 용도 | 메시지 예시 |
| --- | --- | --- | --- | --- |
| Success | 녹색 | 원형 체크 | 작업 성공 및 완료 | 저장되었습니다. |
| Info | 파란색 | 정보 표시 | 일반적인 정보 및 안내 | 조회 조건을 입력해 주세요. |
| Warning | 황색·주황색 | 경고 삼각형 | 주의 또는 대응 필요 | 장비 연결이 불안정합니다. |
| Error | 빨간색 | 오류 표시 | 작업 실패 및 오류 | 차량 정보를 불러오지 못했습니다. |

메시지 상태에 따른 색상과 아이콘은 공통 디자인 기준을 적용하며, 색상만으로 상태를 전달하지 않는다.

**확인** — 메시지에서 작업 대상, 결과 및 다음 행동을 파악할 수 있는지 확인한다. 확인창의 버튼 명칭과 상태별 색상·아이콘·텍스트가 일관되게 적용되는지 점검한다.

### FE-08 알림 메시지 공통화와 처리 · 필수 후보

알림 메시지는 공통 컴포넌트 또는 공통 모듈을 통해 호출한다. 개별 화면에서 동일한 기능의 알림 컴포넌트를 중복 구현하지 않으며, 브라우저 기본 `alert()`, `confirm()`, `prompt()`를 직접 사용하지 않는다.

공통 API 오류 처리와 화면별 업무 오류 처리를 구분하고, 동일한 오류에 대한 메시지가 중복 출력되지 않도록 한다.

사용자 확인이 필요한 작업은 확인 이후에만 API 요청을 전송하며, 취소 시 요청을 전송하지 않는다. 요청 처리 중에는 중복 실행을 방지하고, 서버 처리 결과를 확인한 이후 성공 또는 실패 메시지를 표시한다.

대화상자는 키보드 조작, 초점 이동 및 초점 복귀를 지원하며, 알림 유형에 적합한 웹 접근성 속성을 적용한다.

**작업 처리 흐름**

- 작업 버튼 클릭 → Confirm Dialog 표시
- 취소 또는 닫기 → API 요청 없이 기존 화면 유지
- 실행 확인 → API 요청 및 중복 실행 방지 → 서버 처리 결과 확인 → 성공 또는 실패 메시지 표시

**확인** — 알림 호출이 공통 모듈을 사용하는지, 브라우저 기본 대화상자를 직접 호출하는 코드가 있는지 확인한다. 확인·취소에 따른 API 요청 여부, 중복 실행 방지, 오류 메시지 중복 출력, 키보드 조작 및 초점 복귀를 검증한다.


### FE-06\~08 세부 적용 기준 · 팀 검토 후보

**상황별 알림 사용 기준**

| 상황 | 알림 유형 |
| --- | --- |
| 일반적인 등록·저장·수정 전 | 별도 확인창 없음 |
| 등록·저장·수정 완료 | Toast |
| 삭제 전 | Confirm Dialog |
| 삭제 완료 | Toast |
| 조회 결과 없음 | Empty State |
| 조회 실패 | Inline Message / Toast |
| 필수 입력값 누락 | Inline Message |
| 입력값 형식 오류 | Inline Message |
| 중복 데이터 입력 | Inline Message |
| 중요한 승인·반려 처리 | Confirm Dialog |
| 승인·반려 완료 | Toast |
| 미저장 상태에서 화면 이탈 | Confirm Dialog |
| 세션 만료 | Alert Dialog |
| 작업을 계속할 수 없는 오류 | Alert Dialog |
| 미등록 차량 감지 | Notification |
| 소독 이력 확인 필요 | Notification |
| 장비 연결 장애 | Banner |
| 시스템 점검 안내 | Banner |

**표시 위치 및 유지 시간**

| 유형 | 표시 위치 | 유지 시간 |
| --- | --- | --- |
| Alert Dialog | 화면 중앙 | 사용자 확인 시까지 |
| Confirm Dialog | 화면 중앙 | 사용자 선택 시까지 |
| Toast | 화면 우측 상단 | 3\~5초 (읽을 수 있는 시간 확보) |
| Inline Message | 해당 입력 및 콘텐츠 영역 | 문제 해결 시까지 |
| Notification | 화면 우측 상단 | 중요도에 따라 설정 |
| Banner | 화면 상단 | 해당 상황 종료 시까지 |

중요한 오류나 대응이 필요한 관제 이벤트는 일시적인 알림이 사라진 이후에도 관련 화면이나 알림 목록에서 확인할 수 있도록 한다. 표시 위치와 유지 시간은 국제 표준이 아닌 프로젝트 자체 기준으로, 팀 검토 후 확정한다. Snackbar는 별도 구현 대상에서 제외하며, 삭제 후 실행 취소 기능은 전제하지 않는다. 구체적인 관제 이벤트 및 업무 흐름은 확정된 요구사항을 따른다.

**유형별 표시 예시**

| 유형 | 표시 내용 예시 | 조작 |
| --- | --- | --- |
| Alert Dialog | 세션 만료 — 로그인 세션이 만료되었습니다. 다시 로그인해 주세요. | 확인 |
| Confirm Dialog | 차량 정보 삭제 — 선택한 차량 정보 3건을 삭제하시겠습니까? 삭제된 정보는 복구할 수 없습니다. | 취소 / 삭제 |
| Toast | 저장되었습니다. | 자동 닫힘 |
| Inline Message | 차량번호 입력란 — 차량번호 형식에 맞게 입력해 주세요. | 입력값 정정 |
| Notification | 미등록 차량 감지 — 등록 정보가 확인되지 않은 차량이 감지되었습니다. | 상세 보기 |
| Banner | 장비 연결이 끊겼습니다. | 상태 안내 |

**참고 자료**

| 출처 | 참고 내용 |
| --- | --- |
| [KRDS 확인 가이드라인](https://www.krds.go.kr/html/site/global/global_11.html) | 사용자 실행 확인 기준 |
| [KRDS 오류 가이드라인](https://www.krds.go.kr/html/site/global/global_07.html) | 오류 메시지 처리 기준 |
| [IBM Carbon Design System](https://www.carbondesignsystem.com/building-blocks/core/patterns/notifications) | 알림 유형별 사용 기준 |
| [Apple HIG - Alerts](https://developer.apple.com/design/human-interface-guidelines/alerts) | 대화상자 사용 기준 |
| [Nielsen Norman Group](https://www.nngroup.com/articles/confirmation-dialog/) | 확인창 UX 설계 |
| [W3C WAI-ARIA](https://www.w3.org/WAI/ARIA/apg/patterns/alertdialog/) | 대화상자 접근성 |

### FE-09 개발 환경 및 기술 스택 · 적용 기준 후보

| 항목 | 적용 기술 |
| --- | --- |
| 언어 | JavaScript |
| Node.js | v24.18.1 (사용자 설치 버전 확인, 팀 환경 검증 필요) |
| 프레임워크 / 빌드 | Vue 3 / Vite |
| 패키지 관리자 | npm |
| 상태 관리 / 라우팅 | Pinia / Vue Router |
| HTTP 통신 | Axios |
| 날짜 처리 | Day.js |
| 지도 | Kakao Maps JavaScript API |
| 차트 | Vue ECharts (Apache ECharts 기반) |
| UI | Element Plus |
| 아이콘 | Lucide (lucide-vue-next 등 실제 설치 패키지 확인) |
| 스타일 | CSS 기본 + SCSS 선택적 사용 |
| 유틸리티 CSS | UnoCSS |
| 공통 디자인 변수 | CSS Variables |
| 실시간 통신 | SSE 우선, WebSocket / Polling 검토 |
| 코드 검사 / 포맷 | ESLint (eslint-plugin-vue) / Prettier |
| 스타일 검사 | Stylelint |
| 편집 환경 | EditorConfig |

외부 라이브러리는 무료 및 상업적 이용이 가능한 기술을 우선 선정하고 동일 역할의 라이브러리를 중복 도입하지 않는다. Kakao Maps는 무료 제공량 초과 시 비용이 발생할 수 있으므로 이용약관과 호출량을 확인한다. 상세 버전은 package.json, lockfile 및 실행 환경과 일치시킨다.

**확인** — 실제 설치 버전, 라이선스, 라이브러리 중복 및 빌드 호환성을 확인한다.

### FE-10 코드 스타일 및 명명 · 적용 기준 후보

Vue 공식 Style Guide와 Airbnb JavaScript Style Guide를 참고하며 자체 프로젝트 규칙을 우선 적용한다.

| 항목 | 적용 기준 |
| --- | --- |
| 들여쓰기 | 공백 4칸 (Space), Tab 사용 금지 |
| 최대 줄 길이 | 120자 기준 |
| 인코딩 / 개행 | UTF-8 / LF |
| 문자열 / 세미콜론 | 작은따옴표 / 세미콜론 사용 (JS 기준) |
| 중괄호 | K&R |
| 연속 빈 줄 | 최대 1줄 |
| 파일 마지막 개행 / 후행 공백 | 개행 필수 / 후행 공백 금지 |
| 폴더명 | kebab-case |
| Vue 컴포넌트 | PascalCase (VehicleTable.vue) |
| 화면 컴포넌트 | PascalCase + View (VehicleListView.vue) |
| JS 파일 / 변수 / 함수 | camelCase (vehicleApi.js, vehicleNumber, getVehicleList) |
| 상수 / 환경 변수 | UPPER\_SNAKE\_CASE |
| Composable | use + 기능명 (useVehicleSearch.js) |
| Store 파일 / 함수 | vehicleStore.js / useVehicleStore() |
| Boolean | is, has, can 등 |
| CSS 클래스 / 스타일 파일 | BEM 또는 kebab-case / kebab-case |

Prettier는 useTabs: false, tabWidth: 4로 설정하며 YAML에는 공백 2칸을 적용한다.

**확인** — Prettier, ESLint, EditorConfig의 설정이 자체 규칙과 충돌하지 않는지 확인한다.

### FE-11 프로젝트 구조와 책임 분리 · 권장 후보

역할별 디렉터리 구조를 기본으로 사용한다. 화면과 컴포넌트는 관리할 파일이 늘어날 때 각 디렉터리 안에서 업무별로 나눌 수 있다. 이 기준은 Notion의 에이전트용 첨부 설명에 기록된 선택을 반영한다.

| 경로 | 역할 |
| --- | --- |
| `src/api/` | 공통 Axios 인스턴스와 업무별 API 모듈 |
| `src/assets/` | 정적 이미지·폰트와 FE-15의 공통 스타일 |
| `src/components/` | 재사용 컴포넌트. 필요할 때 `common/`, `vehicle/` 등 사용 |
| `src/composables/`, `src/stores/` | 재사용 반응형 로직과 공유 상태 |
| `src/constants/`, `src/utils/` | 상수·업무 코드와 공통 처리 함수 |
| `src/layouts/`, `src/router/` | 공통 레이아웃, 라우팅, 화면 접근 제어 |
| `src/views/` | 라우터와 연결되는 페이지. 필요할 때 `auth/`, `vehicle/` 등 사용 |
| `src/main.js`, `src/App.vue` | 앱 진입점과 루트 컴포넌트 |

공통 스타일의 위치와 관리 기준은 FE-15를 따른다. `@/` 별칭은 `src/`를 가리킨다. 필요한 디렉터리만 생성한다.

**확인** — 화면·컴포넌트·API 메서드·상태가 역할에 맞는 경로에 있는지, 불필요한 계층과 순환 참조가 생겼는지 확인한다.

### FE-12 JavaScript 및 Vue 작성 · 적용 기준 후보

| 항목 | 적용 기준 |
| --- | --- |
| 변수 선언 | const 우선, 재할당 시 let, var 금지 |
| 비교 | ===, !== |
| 비동기 / 예외 | async/await 우선, try/catch/finally 필요 시 사용 |
| 데이터 처리 | Template Literal, map/filter/find, Optional Chaining, Nullish Coalescing 활용 |
| 매직 넘버·문자열 | 의미 있는 상수로 분리 |
| Vue API | Composition API + `<script setup>` |
| 파일 순서 | Script → Template |
| Props / Emits | defineProps() / defineEmits() |
| 외부 공개 | 필요한 경우 defineExpose() |
| 바인딩 | : 및 @ 축약 문법 |
| 반복 렌더링 | v-for 및 안정적인 고유 key |
| 조건 렌더링 | v-if / v-show 목적에 맞게 사용, 같은 요소에서 v-for와 혼용 금지 |
| Template 연산 | 복잡한 연산은 computed 또는 함수로 분리 |
| v-html | 원칙적으로 금지 |
| Props 수정 | 직접 수정하지 않고 Emit 등으로 변경 요청 |
| Slot | # 축약 문법, kebab-case, Named Slot 및 Scoped Slot 필요 시 사용 |

Props는 데이터와 설정 전달, Emits는 이벤트 전달, Slot은 사용자 정의 UI 삽입에 사용한다. 공통 DataGrid, Dialog, PageHeader, SearchCondition 등에서 Slot을 활용하되 불필요하게 분리하지 않는다.

```javascript
<AppPageHeader title="차량 관리">
    <template #actions>
        <el-button type="primary">차량 등록</el-button>
    </template>
</AppPageHeader>
```

**스킬 활용 (권장)** — 브라우저 API 또는 복잡한 폼·템플릿 동작 구현 시 `modern-web-guidance`를 활용하여 웹 표준과 구현 방식을 확인한다.

**확인** — 컴포넌트가 화면 조합에 집중하고 반복되는 로직은 Composable 또는 Store 등으로 분리됐는지 확인한다.

### FE-13 반응형 데이터 및 상태 관리 · 적용 기준 후보

| 항목 | 적용 기준 |
| --- | --- |
| 반응형 데이터 | ref() 우선, 객체 단위는 필요 시 reactive() |
| 파생 데이터 | computed() |
| 변경 감지 | watch(), 필요한 경우 watchEffect() |
| DOM 접근 | Template Ref 우선, Vue 3.5 이상은 useTemplateRef() |
| DOM 갱신 / 초기 접근 | nextTick() / onMounted() |
| 리소스 해제 | onUnmounted() |
| 전역 상태 | Pinia Setup Store 권장 |
| 화면 내부 상태 | ref, reactive |
| Store 반응성 유지 | storeToRefs() |
| 상태 변경 | Store Action 우선 |
| 영구 저장 | 필요한 데이터만 적용 |

직접적인 DOM 탐색을 지양하며, 여러 화면 또는 컴포넌트에서 공유할 이유가 없는 상태는 전역 Store에 저장하지 않는다.

### FE-14 API 및 라우팅 · 적용 기준 후보

| 항목 | 적용 기준 |
| --- | --- |
| API 호출 | 공통 Axios 인스턴스 + 기능별 API 모듈 |
| Base URL | 환경 변수 |
| 인증 / 공통 오류 | Axios Interceptor |
| 정상 응답 | 백엔드 계약 준수 |
| 오류 응답 | ProblemDetail (RFC 9457), code 및 errors 필드 계약 준수 |
| 요청 취소 | AbortController |
| 로딩 / 중복 요청 | 요청 상태 관리 및 중복 방지 |
| URL | kebab-case |
| Router 이름 | 일관된 명명 |
| 페이지 로딩 | Lazy Loading |
| 인증·권한 | Navigation Guard 및 Route Meta |
| 예외 경로 | 404 / 403 처리 |

Vue 컴포넌트에서 Axios를 직접 호출하지 않는다. 공통 오류와 업무 오류의 중복 알림은 FE-08에 따라 방지한다. 실제 인증·인가 판정은 백엔드가 수행한다.

### FE-15 스타일 작성 및 관리 · 적용 기준 후보

**CSS 기본 + SCSS 선택적 사용 + UnoCSS 유틸리티 활용**

디자인 관련 스타일은 외부 공통 스타일시트에서 관리하며, 화면별 스타일 파일을 원칙적으로 생성하지 않는다. Vue 파일에서는 클래스만 사용하고 내부 Style 태그 및 스타일 파일 Import를 작성하지 않는다.

| 기술 | 사용 범위 |
| --- | --- |
| CSS | 기본 디자인, 색상, 폰트, 테두리, 그림자, 공통 컴포넌트 |
| SCSS | CSS만으로 처리하기 어려운 반복 생성, Mixin, Function, 복잡한 테마 |
| UnoCSS | Padding, Margin, Gap, Flex, Grid, 크기, 정렬, 표시 여부 |
| CSS Variables | 공통 색상, 여백, 폰트, 크기 등 디자인 변수 |
| Element Plus | 공통 UI 및 테마 |

SCSS는 빌드 시 CSS로 변환된다. 과도한 중첩 및 반복 Mixin으로 출력 CSS가 불필요하게 커지지 않도록 한다.

**폴더 구조**

```txt
src/assets/styles/
├── main.css
├── base/
│   ├── reset.css
│   ├── variables.css
│   └── typography.css
├── layouts/
│   ├── page.css
│   ├── header.css
│   └── sidebar.css
├── components/
│   ├── button.css
│   ├── table.css
│   ├── form.css
│   ├── dialog.css
│   ├── card.css
│   ├── search.css
│   ├── map.css
│   └── chart.css
├── themes/
│   └── element-plus.scss
└── abstracts/
    ├── _mixins.scss
    └── _functions.scss
```

| 항목 | 적용 기준 |
| --- | --- |
| 스타일 진입점 | main.js에서 공통 CSS, 필요한 SCSS, UnoCSS를 로드 |
| 스타일 분류 | 역할 및 공통 컴포넌트 단위 |
| 클래스 명명 | BEM 기반, 전역 충돌 방지 |
| 레이아웃 및 간격 | UnoCSS 적극 활용 |
| 임의 값 | p-\[13px\] 등 지양, 공통 간격 기준 우선 |
| 색상·폰트·테두리 | 공통 CSS 및 CSS Variables 우선 |
| 컨트롤 강조 테두리 | 버튼·입력창 등 테두리가 있는 컨트롤은 포커스·호버·선택 강조를 실제 박스의 외곽과 모서리에 맞춘다. 강조 전후 크기와 배치를 유지하고, 키보드 포커스는 주변 색과 구분되도록 표시한다. |
| SCSS 중첩 | 최대 3단계 권장 |
| SCSS 모듈 | @use, @forward |
| 인라인 스타일 | 동적 스타일이 필요한 경우만 허용 |
| !important | 지양 |
| 특수 화면 | 공통 스타일로 해결하기 어려운 경우에만 전용 스타일 허용 |
| 스타일 검사 / 포맷 | Stylelint / Prettier |

공통 CSS에서 디자인을 정의하고 UnoCSS에서는 배치를 조정한다. 공통 클래스와 유틸리티가 동일한 속성을 중복 선언하지 않도록 역할을 분리한다. UnoCSS의 초기화 및 우선순위는 Element Plus와 충돌하지 않도록 구성한다.

```javascript
<template>
    <div class="page flex flex-col gap-4 p-6">
        <div class="flex items-center justify-between">
            <h2 class="page-title">차량 관리</h2>
            <el-button type="primary">등록</el-button>
        </div>
        <div class="search-panel flex items-center gap-3 p-4">
            <el-input placeholder="차량번호" />
            <el-button>조회</el-button>
        </div>
        <div class="table-panel w-full">
            <el-table :data="vehicles" />
        </div>
    </div>
</template>
```

page, page-title, search-panel, table-panel은 공통 CSS에서 관리하고 flex, gap-4, p-6 등은 UnoCSS를 사용한다.

**확인** — Vue 내부 Style 태그나 개별 스타일 Import가 없는지, 공통 디자인이 재사용되는지, 유틸리티와 공통 스타일이 충돌하지 않는지 검사한다. 키보드로 이동하며 강조 테두리가 실제 컨트롤 크기와 모서리에 맞고 인접 요소를 침범하지 않는지 확인한다.

### FE-16 외부 라이브러리 및 실시간 데이터 · 권장 후보

| 라이브러리 | 적용 목적 |
| --- | --- |
| Kakao Maps | 실시간 차량 위치, GPS 이동 경로(Polyline), 시설 위치·진입 범위 |
| Vue ECharts (Apache ECharts 기반) | 통계, 센서 데이터 및 예지보전 차트 |
| Element Plus | 테이블, 입력 양식, 팝업, 알림 등 |
| Lucide | 공통 아이콘 |
| UnoCSS | 레이아웃, 간격 조정 |

통계 및 센서 데이터 등 모든 차트는 Vue ECharts로 구현하고 공통 차트 컴포넌트(`src/components/ConsoleChart.vue`)를 재사용한다. 기존 SVG·Canvas 직접 구현 차트도 공통 차트 컴포넌트로 통일한다. Apache ECharts는 Vue ECharts의 차트 엔진으로 함께 사용한다.

| 항목 | 적용 기준 |
| --- | --- |
| 서버 단방향 실시간 전달 | SSE 우선 검토 |
| 양방향 | 필요 시 WebSocket |
| 주기적 조회 | 필요 시 Polling |
| 연결 관리 | 재연결·예외 처리, 종료 시 해제 |
| 데이터 갱신 | 식별자·수집 시간 기준 중복 제거, 변경 데이터 중심 갱신 |
| 지도 | 기존 마커 및 Polyline 갱신, GPS 수집 시간순 연결 |

GPS 좌표 사이의 선은 실제 도로 경로를 보장하지 않는다. 방역 판단 및 시설 진입 판정은 백엔드에서 수행한다.

### FE-17 날짜 및 데이터 처리 · 적용 기준 후보

| 항목 | 적용 기준 |
| --- | --- |
| 날짜 처리 | Day.js |
| 서버 통신 날짜 | ISO 8601, 시간대 계약 준수 |
| 화면 표시 시간대 | KST |
| 날짜 / 일시 | YYYY-MM-DD / YYYY-MM-DD HH\:mm\:ss |
| 날짜·숫자 포맷팅 | 공통 함수 |
| 상태 코드 | Constants |
| 빈 데이터 | null, 빈 문자열, 빈 배열 구분 |
| GPS 좌표 | 위도·경도 숫자 타입 유지 |

### FE-18 성능 및 보안 · 적용 기준 후보

| 항목 | 적용 기준 |
| --- | --- |
| 화면 로딩 | Lazy Loading |
| 검색 / 고빈도 이벤트 | Debounce / 필요한 경우 Throttle |
| 대용량 목록 | 서버 페이징 우선, Virtual Scrolling 검토 |
| API | 중복 호출 방지 |
| 이벤트·타이머·실시간 연결 | 종료 시 해제 |
| CSS / 라이브러리 | 중복 스타일 제거, 필요한 모듈 위주 Import |
| 인증 | 백엔드 JWT 정책 준수 |
| 토큰 저장·갱신 | 백엔드 인증 정책에 따라 결정 |
| 환경 변수 | .env, VITE\_ 값은 클라이언트 공개 정보로 취급 |
| 비밀값 | 프런트엔드 코드 저장 금지 |
| 사용자 입력 | XSS 및 입력값 검증, 백엔드 검증 병행 |
| 민감정보 및 오류 | 콘솔·화면에 내부 정보 노출 금지 |

### FE-19 주석, 테스트 및 자동 검증 · 권장 후보

| 항목 | 적용 기준 |
| --- | --- |
| 주석 언어 | 한국어 |
| 주석 내용 | 구현 목적·작성 이유 및 팀원의 기술 이해에 도움이 되는 학습용 설명 (COM-06) |
| 공통 함수 | 필요한 경우 JSDoc |
| 미완성 / 수정 필요 | TODO / FIXME |
| 미사용 코드 | 주석 처리 대신 제거 |
| 단위 테스트 | Vitest 권장 |
| 컴포넌트 테스트 | Vue Test Utils 권장 |
| E2E 테스트 | Playwright 검토 |
| 코드·스타일 검사 | ESLint, eslint-plugin-vue, Stylelint |
| 자동 포맷 | Prettier |
| 빌드 / CI | Vite / GitHub Actions |

주석과 JSDoc 본문의 줄바꿈은 공통 규칙 COM-06을 따른다.

규칙 검사 및 빌드 실패 시 원인을 해결하고 재검증한 후 코드 통합을 진행한다. 기존 알림 및 오류 처리 기준은 FE-06\~08을 그대로 적용한다.


### 프론트엔드 참고 자료

| 기술 | 참고 자료 |
| --- | --- |
| Vue | [Vue Style Guide](https://vuejs.org/style-guide/) |
| JavaScript | [Airbnb JavaScript Style Guide](https://github.com/airbnb/javascript) |
| 지도 | [Kakao Maps](https://apis.map.kakao.com/web/) |
| 차트 | [Vue ECharts](https://github.com/ecomfe/vue-echarts) / [Apache ECharts](https://echarts.apache.org/) |
| UI | [Element Plus](https://element-plus.org/) |
| 아이콘 | [Lucide](https://lucide.dev/) |
| 유틸리티 CSS | [UnoCSS](https://unocss.dev/) |
| SCSS | [Sass](https://sass-lang.com/) |
| 클래스 명명 | [BEM](https://getbem.com/) |

추가 검토 및 미확정 사항은 별도 하위 페이지에서 관리한다.
