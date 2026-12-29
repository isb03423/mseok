package com.mobility.mseok.domain.operations.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;

import com.mobility.mseok.domain.operations.dto.OperationRequests.ArrivalDecision;
import com.mobility.mseok.domain.operations.dto.OperationRequests.ManualDecision;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

class LivestockVisitServiceTest {

    private static final Scope ACTOR = new Scope(40L, 200L);

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-23T00:00:00Z"), ZoneOffset.UTC);
    private final OffsetDateTime now = OffsetDateTime.now(clock);
    private final OperationRepository db = mock(OperationRepository.class);
    private final VisitCommandService visits = mock(VisitCommandService.class);
    private final LivestockVisitService service = new LivestockVisitService(db, visits, clock);

    @Test
    void approvalOpensGateAndRecordsEntry() {
        arrival(null, now.plusHours(1));
        when(db.update(contains("UPDATE disinfection SET used_at"), anyMap())).thenReturn(1);

        service.decide(ACTOR, 1L, new ArrivalDecision(ManualDecision.APPROVED, "무시되는 사유"));

        Map<String, ?> saved = savedParams();
        assertThat(saved.get("command")).isEqualTo("OPEN");
        assertThat(saved.get("result")).isEqualTo("ENTERED");
        assertThat(saved.get("reason")).isNull();
        assertThat(saved.get("actor")).isEqualTo(40L);
        assertThat(saved.get("at")).isEqualTo(now);
    }

    @Test
    void rejectionHoldsGateAndStoresTrimmedReason() {
        arrival(null, now.minusSeconds(1));

        service.decide(ACTOR, 1L, new ArrivalDecision(ManualDecision.REJECTED, "  방역 점검  "));

        Map<String, ?> saved = savedParams();
        assertThat(saved.get("command")).isEqualTo("HOLD");
        assertThat(saved.get("result")).isEqualTo("NOT_ENTERED");
        assertThat(saved.get("violation")).isEqualTo("ENTRY_REJECTED");
        assertThat(saved.get("detectedAt")).isEqualTo(now);
        verify(visits).notifyViolation(eq(1L), eq(ACTOR.facilityId()), eq("진입 거절 차량"), anyString());
        assertThat(saved.get("reason")).isEqualTo("방역 점검");
    }

    @Test
    void sameDecisionIsIdempotent() {
        // 승인 뒤에 필증이 만료되고 진입 결과가 확정돼도 같은 승인은 저장된 결과를 돌려준다.
        Map<String, Object> entry = arrival("APPROVED", now.minusHours(1));
        entry.put("entry_result", "ENTERED");
        Map<String, Object> stored = Map.of("decision", "APPROVED");
        when(db.one(anyString(), anyMap())).thenReturn(stored);

        assertThat(service.decide(ACTOR, 1L, new ArrivalDecision(ManualDecision.APPROVED, null))).isEqualTo(stored);
        verify(db, never()).update(anyString(), anyMap());
    }

    @Test
    void conflictingDecisionIsRejected() {
        arrival("APPROVED", now.plusHours(1));

        assertThatThrownBy(() -> service.decide(ACTOR, 1L, new ArrivalDecision(ManualDecision.REJECTED, "사유")))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));
        verify(db, never()).update(anyString(), anyMap());
    }

    @Test
    void visitOfOtherFacilityIsNotFound() {
        when(visits.lockVisit(ACTOR, 1L)).thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        assertThatThrownBy(() -> service.decide(ACTOR, 1L, new ArrivalDecision(ManualDecision.APPROVED, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
        verify(db, never()).update(anyString(), anyMap());
    }

    @Test
    void listScopesToOwnFacilityAndComputesCanDecide() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("judgment", "FULFILLED");
        row.put("validUntil", now.plusHours(1));
        row.put("decision", null);
        row.put("entryResult", "WAITING");
        ArgumentCaptor<Map<String, Object>> params = captor();
        when(db.list(contains("e.facility_id = :facility"), params.capture())).thenReturn(List.of(row));
        when(db.count(anyString(), anyMap())).thenReturn(21L);

        Map<String, Object> page = service.list(ACTOR, 1, 20);

        assertThat(params.getValue()).containsEntry("facility", 200L).containsEntry("offset", 20L)
                .containsEntry("limit", 20);
        assertThat(row).containsEntry("canDecide", true).doesNotContainKey("entryResult");
        assertThat(page.get("items")).isEqualTo(List.of(row));
    }

    private Map<String, Object> arrival(String decided, OffsetDateTime validUntil) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("judgment", "FULFILLED");
        entry.put("entry_result", "WAITING");
        entry.put("disinfection_id", 7L);
        entry.put("manual_decision", decided);
        when(visits.lockVisit(ACTOR, 1L)).thenReturn(entry);
        when(db.optional(anyString(), anyMap(), any(RowMapper.class))).thenReturn(new LivestockVisitService.DecisionCertificate(validUntil, ACTOR.facilityId(), false));
        return entry;
    }

    private Map<String, ?> savedParams() {
        ArgumentCaptor<Map<String, Object>> params = captor();
        verify(db).update(contains("entry_result_at = :at"), params.capture());
        return params.getValue();
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> captor() {
        return ArgumentCaptor.forClass(Map.class);
    }
}
