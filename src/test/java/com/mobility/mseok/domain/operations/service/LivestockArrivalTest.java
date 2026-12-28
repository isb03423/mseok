package com.mobility.mseok.domain.operations.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LivestockArrivalTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(textBlock = """
            DISINFECT_OK, , true, INFO, 차량 도착 · 소독필증 유효
            REDISINFECT_OK, , true, INFO, 차량 도착 · 소독필증 유효
            EXPIRED, , false, WARNING, 차량 도착 · 소독필증 만료
            NO_RECORD, NO_RECORD, false, WARNING, 차량 도착 · 소독 기록 없음
            UNREGISTERED, UNREGISTERED, false, WARNING, 차량 도착 · 미등록 차량
            NO_REDISINFECT_AFTER_RISK, NO_REDISINFECT_AFTER_RISK, false, WARNING, 차량 도착 · 재소독 미확인
            RECOGNITION_FAIL, RECOGNITION_FAIL, false, WARNING, 차량 도착 · 번호판 인식 실패
            """)
    void mapsJudgmentReason(String reason, String violationType, boolean awaitingDecision, String severity,
            String title) {
        LivestockArrival arrival = LivestockArrival.of(reason);

        assertThat(arrival.violationType()).isEqualTo(violationType);
        assertThat(arrival.awaitingDecision()).isEqualTo(awaitingDecision);
        assertThat(arrival.severity()).isEqualTo(severity);
        assertThat(arrival.title()).isEqualTo(title);
        assertThat(arrival.message()).contains("도착").doesNotContain("진입했습니다", "농가");
    }

    @Test
    void rejectsUnknownReason() {
        assertThatThrownBy(() -> LivestockArrival.of("UNKNOWN")).isInstanceOf(IllegalArgumentException.class);
    }
}
