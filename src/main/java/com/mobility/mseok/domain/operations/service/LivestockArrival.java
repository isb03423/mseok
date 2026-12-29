package com.mobility.mseok.domain.operations.service;

/** 축산관계시설 도착 판정 사유별 위반 유형, 승인 가능 여부와 알림 내용. 차단기는 사유와 관계없이 HOLD다. */
record LivestockArrival(String violationType, boolean awaitingDecision, String severity, String title,
        String message) {

    static LivestockArrival of(String judgmentReason) {
        return switch (judgmentReason) {
            case "DISINFECT_OK", "REDISINFECT_OK" -> new LivestockArrival(null, true, "INFO", "차량 도착 · 소독필증 유효",
                    "소독필증이 유효한 차량이 도착해 진입 승인을 기다리고 있습니다.");
            // 필증 만료는 시설 관리자에게만 알리고 통합관리자의 위반 탐지 대상에서는 제외한다.
            case "EXPIRED" -> new LivestockArrival(null, false, "WARNING", "차량 도착 · 소독필증 만료",
                    "소독필증이 만료된 차량이 도착해 진입을 통제하고 있습니다.");
            // 이전 판정도 번호판 정정 시 같은 필증 없음 사유로 비교한다.
            case "NO_RECORD", "CERTIFICATE_USED" -> violation("NO_RECORD", "소독 이력 없음", "사용 가능한 소독필증이 없는 차량이");
            case "UNREGISTERED" -> violation(judgmentReason, "미등록 차량", "등록되지 않은 차량이");
            case "NO_REDISINFECT_AFTER_RISK" -> violation(judgmentReason, "재소독 미확인",
                    "위험지역 방문 후 재소독이 확인되지 않은 차량이");
            // 번호판 미확정은 시설에서 정정할 수 있도록 도착 기록과 시설 알림만 남긴다.
            case "RECOGNITION_FAIL" -> new LivestockArrival(null, false, "WARNING", "차량 도착 · 번호판 인식 실패",
                    "번호판을 확인할 수 없는 차량이 도착해 진입을 통제하고 있습니다.");
            default -> throw new IllegalArgumentException("알 수 없는 판정 사유: " + judgmentReason);
        };
    }

    private static LivestockArrival violation(String type, String title, String subject) {
        return new LivestockArrival(type, false, "WARNING", "차량 도착 · " + title,
                subject + " 축산관계시설에 도착해 진입을 통제하고 있습니다.");
    }
}
