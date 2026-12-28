
package com.mobility.mseok.domain.operations.service;

import java.time.OffsetDateTime;

public record EntryJudgment(String judgment, String reason, String gateCommand, Long disinfectionId, Long riskEntryId) {

    static EntryJudgment evaluate(String plate, Long vehicleId, OffsetDateTime attempt, Disinfection last,
            Long unaddressedRiskId, boolean earlierRisk) {
        if (plate == null) {
            return check("RECOGNITION_FAIL", null, null);
        }
        if (vehicleId == null) {
            return check("UNREGISTERED", null, null);
        }
        if (unaddressedRiskId != null) {
            return check("NO_REDISINFECT_AFTER_RISK", last == null ? null : last.id(), unaddressedRiskId);
        }
        if (last == null) {
            return new EntryJudgment("UNFULFILLED", "NO_RECORD", "HOLD", null, null);
        }
        if (last.used()) {
            return new EntryJudgment("UNFULFILLED", "CERTIFICATE_USED", "HOLD", last.id(), null);
        }
        if (!last.validUntil().isAfter(attempt)) {
            return new EntryJudgment("UNFULFILLED", "EXPIRED", "HOLD", last.id(), null);
        }
        return new EntryJudgment("FULFILLED", earlierRisk ? "REDISINFECT_OK" : "DISINFECT_OK", "OPEN",
                last.id(), null);
    }

    private static EntryJudgment check(String reason, Long disinfectionId, Long riskEntryId) {
        return new EntryJudgment("NEEDS_CHECK", reason, "HOLD", disinfectionId, riskEntryId);
    }

    record Disinfection(long id, OffsetDateTime completedAt, OffsetDateTime validUntil, boolean used) {
    }
}
