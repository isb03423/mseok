import { createApp } from 'vue';

import App from './App.vue'
import router from './router'
// UnoCSS가 만드는 유틸리티 스타일을 먼저 읽고, 프로젝트의 공통 스타일을 이어서 읽습니다.
import 'virtual:uno.css'
import './assets/styles/main.css'
// 화면에서 사용하는 Element Plus 컴포넌트 스타일만 선택해 로드하고 앱 테마 변수로 덮어씁니다.
import 'element-plus/theme-chalk/base.css';
import 'element-plus/theme-chalk/el-message.css';
import 'element-plus/theme-chalk/el-notification.css';
import 'element-plus/theme-chalk/el-overlay.css';
import 'element-plus/theme-chalk/el-dialog.css';
import 'element-plus/theme-chalk/el-scrollbar.css';
import 'element-plus/theme-chalk/el-table.css';
import 'element-plus/theme-chalk/el-table-column.css';
import 'element-plus/theme-chalk/el-checkbox.css';
import 'element-plus/theme-chalk/el-popper.css';
import './assets/styles/themes/element-plus.css';
import './assets/styles/components/feedback.css';
// 관제 화면들은 공통 카카오맵의 로딩 상태와 마커 스타일을 사용합니다.
import './assets/styles/components/kakao-map.css';
// 종합현황의 전용 배치는 공통 콘솔 스타일 뒤에 불러옵니다.
import './assets/styles/components/admin-overview.css'
// 차량 조회 화면도 공통 테마를 공유하고, 표와 상세 패널 배치만 별도로 정의합니다.
import './assets/styles/components/admin-vehicle-registration.css'
// 출입 이력은 차량 조회의 공통 카드 스타일을 사용한 뒤 전용 배치를 적용합니다.
import './assets/styles/components/admin-vehicle-visits.css'
// GPS 관제는 기존 차량 카드 위에 지도와 목록, 차트 배치를 추가합니다.
import './assets/styles/components/admin-gps-monitoring.css'
// 거점 종합현황은 공통 카드와 차트를 공유하고 두 열 배치와 상태색을 추가합니다.
import './assets/styles/components/hub-overview.css'
// 이동 경로 조회는 공통 카드 스타일 뒤에 선택 조건과 지도 배치을 추가합니다.
import './assets/styles/components/admin-vehicle-tracks.css'
// 거점소독시설 현황은 공통 카드에 운영 상태와 시설 지도 스타일을 추가합니다.
import './assets/styles/components/admin-disinfection-facilities.css'
// 소독필증 전용 배치가 공통 시설 카드 스타일 뒤에 적용되도록 불러옵니다.
import './assets/styles/components/admin-certificates.css'
// 방역 미이행 화면의 상세 패널과 집계 차트 스타일을 공통 카드 스타일 뒤에 적용합니다.
import './assets/styles/components/admin-violations.css'
// 방역통계는 공통 종합현황 색과 카드에 전용 필터·차트 배치를 추가합니다.
import './assets/styles/components/admin-biosecurity-stats.css'
// 번호판 인식 화면은 공통 조회 스타일 뒤에 카메라 배치와 인쇄 전용 규칙을 불러옵니다.
import './assets/styles/components/hub-plate-recognition.css'
// 소독필증 발급 목록과 미리보기, 인쇄 전용 배치를 불러옵니다.
import './assets/styles/components/hub-certificate-issue.css'
// 거점 탐지는 기존 카메라·조회 카드 스타일 위에 모니터링과 조치 배치를 적용합니다.
import './assets/styles/components/hub-detections.css';
// 소독설비 모니터링의 상단 3열 카드, 2×2 센서 격자, 알림 목록과 추이 차트 배치를 불러옵니다.
import './assets/styles/components/hub-equipment-monitoring.css';

// App.vue를 최상위 컴포넌트로 삼아 Vue 앱을 만듭니다.
const app = createApp(App)

// 화면을 그리기 전에 Vue Router를 등록해 URL에 맞는 화면을 표시합니다.
app.use(router)

// index.html에서 id가 app인 요소를 찾아 그 안에 Vue 화면을 그립니다.
app.mount('#app')
