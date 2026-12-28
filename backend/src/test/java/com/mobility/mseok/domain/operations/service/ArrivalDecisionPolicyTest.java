package com.mobility.mseok.domain.operations.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.mobility.mseok.domain.operations.dto.OperationRequests.ManualDecision;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class ArrivalDecisionPolicyTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-23T09:00:00+09:00");

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void rejectRequiresReason(String reason) {
        assertRejected(() -> validate("FULFILLED", "WAITING", NOW.plusHours(1), ManualDecision.REJECTED, reason),
                ErrorCode.INVALID_INPUT, "거절 사유를 입력해 주세요.");
    }

    @Test
    void approveNeedsNoReason() {
        assertThatCode(() -> validate("FULFILLED", "WAITING", NOW.plusSeconds(1), ManualDecision.APPROVED, null))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNFULFILLED", "NEEDS_CHECK"})
    void onlyFulfilledArrivalCanBeDecided(String judgment) {
        assertRejected(() -> validate(judgment, "WAITING", NOW.plusHours(1), ManualDecision.REJECTED, "사유"),
                ErrorCode.STATE_CONFLICT, "유효한 소독필증이 있는 차량만 진입을 결정할 수 있습니다.");
    }

    @Test
    void recordedEntryResultCannotBeDecided() {
        assertRejected(() -> validate("FULFILLED", "ENTERED", NOW.plusHours(1), ManualDecision.APPROVED, null),
                ErrorCode.STATE_CONFLICT, "출입 결과가 확정된 방문은 판정할 수 없습니다.");
    }

    @Test
    void expiredBeforeApprovalIsRejected() {
        // 필증 상태 조회와 같이 만료 시각에 도달하면 만료로 본다.
        assertRejected(() -> validate("FULFILLED", "WAITING", NOW, ManualDecision.APPROVED, null),
                ErrorCode.STATE_CONFLICT, "소독필증 유효시간이 지나 진입을 승인할 수 없습니다.");
        assertThatCode(() -> validate("FULFILLED", "WAITING", NOW, ManualDecision.REJECTED, "만료"))
                .doesNotThrowAnyException();
    }

    @Test
    void canDecideOnlyUndecidedFulfilledWaitingArrival() {
        assertThat(ArrivalDecisionPolicy.canDecide(null, "FULFILLED", "WAITING")).isTrue();
        assertThat(ArrivalDecisionPolicy.canDecide("APPROVED", "FULFILLED", "WAITING")).isFalse();
        assertThat(ArrivalDecisionPolicy.canDecide(null, "UNFULFILLED", "WAITING")).isFalse();
        assertThat(ArrivalDecisionPolicy.canDecide(null, "FULFILLED", "ENTERED")).isFalse();
    }

    private static void validate(String judgment, String entryResult, OffsetDateTime validUntil,
            ManualDecision decision, String reason) {
        ArrivalDecisionPolicy.validate(judgment, entryResult, validUntil, NOW, decision, reason);
    }

    private static void assertRejected(Runnable action, ErrorCode code, String message) {
        assertThatThrownBy(action::run).hasMessage(message).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(code));
    }
}
