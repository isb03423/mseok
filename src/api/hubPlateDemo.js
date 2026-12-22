// API-07(GET /api/v1/hub/plate-events)은 담당 시설의 번호판 인식 기록에 해당합니다.
// 아래 자료는 실시간 장비 연결 전 화면을 검증하기 위한 합성 차량 및 소독 기록입니다.
const rows = [
  [
    '14:30:18',
    '83다 9012',
    '가축 운반 차량',
    '입차',
    'complete',
    '소독필증 발급 완료',
    '박시운',
    '돼지 운반',
    '홍성 → 예산',
    'LPR-20261210-0001',
  ],
  [
    '14:26:44',
    '12가 3456',
    '사료 운반 차량',
    '입차',
    'complete',
    '소독필증 발급 완료',
    '김시전',
    '사료 운반',
    '홍성 → 보령',
    'LPR-20261210-0002',
  ],
  [
    '14:21:03',
    '91나 5678',
    '분뇨 운반 차량',
    '출차',
    'complete',
    '출차 완료',
    '이시범',
    '분뇨 운반',
    '홍성 → 청양',
    'LPR-20261210-0003',
  ],
  [
    '14:16:37',
    '45버 7789',
    '가축 운반 차량',
    '입차',
    'processing',
    '소독 진행 중',
    '최시연',
    '가축 운반',
    '홍성 → 공주',
  ],
  ['14:12:09', '77가 2468', '사료 운반 차량', '입차', 'error', '번호판 재확인 필요', '', '', ''],
  ['14:11:00', '', '', '입차', 'error', '번호판 미인식', '', '', ''],
]

// 성명이 확인된 시연 기록에는 합성 연락처를 쓰고, 이미 발급된 기록에만 필증번호를 설정합니다.
// 목록 응답에는 최종 번호가 있는 기록만 포함하고 저신뢰도 기록은 남깁니다.
export const HUB_PLATE_EVENTS = rows.filter(([, plate]) => Boolean(plate)).map(
  ([time, plate, kind, direction, status, result, name, cargo, route, certificate], index) => ({
    id: 'plate-demo-' + (index + 1),
    date: '2026-12-10',
    time,
    plate,
    recognizedPlate: index === 0 ? '83다 9013' : plate,
    correctedPlate: index === 0 ? plate : null,
    kind,
    direction,
    status,
    result,
    name,
    cargo,
    route,
    certificate,
    phone: name ? '010-0000-5678' : '',
    registered: status !== 'error',
  }),
)

// 대표 인식 건과 연결된 출입·필증 자료는 같은 탭에 저장한 정정 번호를 공유합니다.
export const DEMO_PLATE_CORRECTION_KEY = 'mseok.hub.demo-plate-correction';
export function loadDemoPlateCorrection() {
  return sessionStorage.getItem(DEMO_PLATE_CORRECTION_KEY) || '';
}
export function saveDemoPlateCorrection(plate) {
  sessionStorage.setItem(DEMO_PLATE_CORRECTION_KEY, plate);
}

// 시연용 필증 초안은 같은 탭에서 인식 건과 차량번호가 일치할 때 복원합니다.
export const DEMO_VISIT_DRAFT_KEY = 'mseok.hub.demo-visit-draft';
export function loadDemoVisitDraft(recognitionId, plateNumber) {
    try {
        const draft = JSON.parse(sessionStorage.getItem(DEMO_VISIT_DRAFT_KEY));
        return draft?.recognitionId === recognitionId && draft.plateNumber === plateNumber ? draft : null;
    } catch {
        return null;
    }
}

export function saveDemoVisitDraft(draft) {
    sessionStorage.setItem(DEMO_VISIT_DRAFT_KEY, JSON.stringify(draft));
}

// 미확정 수동 판정 API의 시연 응답입니다. 같은 인식 건에서 정정 번호가 달라지면 이전 판정을 재사용하지 않습니다.
export const DEMO_ADMISSION_KEY = 'mseok.hub.demo-admission';
export function loadDemoAdmission(recognitionId, plateNumber) {
    const raw = sessionStorage.getItem(DEMO_ADMISSION_KEY);
    if (!raw) return null;
    try {
        const result = JSON.parse(raw);
        return result.recognitionId === recognitionId && result.plateNumber === plateNumber ? result : null;
    } catch {
        return null;
    }
}

export async function submitDemoAdmission({ recognitionId, plateNumber, reason, decision }) {
    if (!recognitionId || !plateNumber || !reason.trim() || !['APPROVED', 'REJECTED'].includes(decision)) {
        throw new Error('출입 사유를 확인해 주세요.');
    }
    // 출입 판정은 사유만 기록하며 도착지는 승인 후 소독필증에 작성합니다.
    const result = { recognitionId, plateNumber, reason: reason.trim(), decision };
    sessionStorage.setItem(DEMO_ADMISSION_KEY, JSON.stringify(result));
    return result;
}
