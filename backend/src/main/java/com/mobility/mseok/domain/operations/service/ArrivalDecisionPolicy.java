package com.mobility.mseok.domain.operations.service;

import java.time.OffsetDateTime;

import com.mobility.mseok.domain.operations.dto.OperationRequests.ManualDecision;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

/** 축산관계시설 도착 건의 승인·거절 가능 조건. */
public final class ArrivalDecisionPolicy {

    private ArrivalDecisionPolicy() {
    }

    /** 도착 뒤에 필증이 만료돼도 거절은 할 수 있으므로 만료 여부는 승인할 때만 확인한다. */
    static boolean canDecide(String decided, String judgment, String entryResult) {
        return decided == null && isFulfilled(judgment) && isWaiting(entryResult);
    }

    static void validate(String judgment, String entryResult, OffsetDateTime validUntil, OffsetDateTime now,
            ManualDecision decision, String reason) {
        if (decision == ManualDecision.REJECTED && (reason == null || reason.isBlank())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "거절 사유를 입력해 주세요.");
        }
        if (!isFulfilled(judgment)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "유효한 소독필증이 있는 차량만 진입을 결정할 수 있습니다.");
        }
        if (!isWaiting(entryResult)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "출입 결과가 확정된 방문은 판정할 수 없습니다.");
        }
        // 도착 뒤에 만료된 필증으로는 진입시키지 않는다. 거절은 만료 뒤에도 기록할 수 있다.
        if (decision == ManualDecision.APPROVED && !isValid(validUntil, now)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "소독필증 유효시간이 지나 진입을 승인할 수 없습니다.");
        }
    }

    private static boolean isFulfilled(String judgment) {
        return "FULFILLED".equals(judgment);
    }

    private static boolean isWaiting(String entryResult) {
        return "WAITING".equals(entryResult);
    }

    private static boolean isValid(OffsetDateTime validUntil, OffsetDateTime now) {
        return validUntil != null && validUntil.isAfter(now);
    }
}
