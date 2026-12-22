package com.mobility.mseok.domain.control.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.ViolationActionCreateRequest;
import com.mobility.mseok.domain.control.dto.ViolationActionResponse;
import com.mobility.mseok.domain.control.dto.ViolationDetailResponse;
import com.mobility.mseok.domain.control.dto.ViolationListResponse;
import com.mobility.mseok.domain.control.repository.ViolationRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 방역 미이행 탐지 목록·상세·조치 서비스(COM-01~03).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ViolationService {

    public static final Set<String> VIOLATION_TYPES = Set.of(
            "NO_RECORD",
            "EXPIRED",
            "UNREGISTERED",
            "NO_REDISINFECT_AFTER_RISK",
            "RECOGNITION_FAIL");
    public static final Set<String> QUERY_REVIEW_STATUSES = Set.of("PENDING", "IN_PROGRESS", "DONE");
    public static final Set<String> ACTION_REVIEW_STATUSES = Set.of("IN_PROGRESS", "DONE");
    public static final Set<String> REVIEW_RESULTS = Set.of("VIOLATION", "FALSE_ALARM", "OTHER");
    public static final Set<String> ACTION_TYPES = Set.of(
            "ISSUE_CERTIFICATE",
            "REDISINFECT",
            "RESTRICT_ENTRY",
            "OTHER");

    private final ViolationRepository violationRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true)
    public ViolationListResponse getViolations(FacilityAccess.Scope scope, Long requestedFacilityId,
            LocalDate fromDate, LocalDate toDate, String violationType, String reviewStatus, String plateNumber,
            int page, int size) {
        long offset = PageInfo.offset(page, size);
        Long effectiveFacilityId = scope.restrict(requestedFacilityId);
        ControlSupport.TimeRange timeRange = ControlSupport.parseDateRange(fromDate, toDate);
        String validatedType = ControlSupport.validateOptionalEnum(violationType, VIOLATION_TYPES, "violationType");
        String validatedReview = ControlSupport.validateOptionalEnum(
                reviewStatus, QUERY_REVIEW_STATUSES, "reviewStatus");
        String normalizedPlate = ControlSupport.normalizeSearchPlate(plateNumber);

        long total = violationRepository.countViolations(
                effectiveFacilityId, timeRange, validatedType, validatedReview, normalizedPlate);
        List<ViolationListResponse.Item> items = total == 0
                ? List.of()
                : violationRepository.findViolations(
                        effectiveFacilityId, timeRange, validatedType, validatedReview, normalizedPlate, offset, size);
        return new ViolationListResponse(items, PageInfo.of(page, size, total));
    }

    @Transactional(readOnly = true)
    public ViolationDetailResponse getViolationDetail(FacilityAccess.Scope scope, long violationId) {
        ViolationRepository.ViolationHeader header = violationRepository.findViolationHeader(violationId)
                .orElseThrow(() -> ControlSupport.notFound("방역 미이행 건을 찾을 수 없습니다."));
        scope.restrict(header.facilityId());

        Optional<ViolationRepository.LatestDisinfectionInfo> latestDisinfection = violationRepository
                .findLatestDisinfection(header.vehicleId(), header.plateNo(), scope.facilityId());
        Optional<OffsetDateTime> latestCertificateValidUntil = violationRepository
                .findLatestIssuedCertificateValidUntil(header.vehicleId(), header.plateNo(), scope.facilityId());

        OffsetDateTime now = clock.now();
        String certificateStatus = latestCertificateValidUntil
                .map(validUntil -> validUntil.isAfter(now) ? "VALID" : "EXPIRED")
                .orElse("NONE");

        ViolationDetailResponse.EntryRecord entryRecord = new ViolationDetailResponse.EntryRecord(
                header.entryId(),
                header.facilityId(),
                header.facilityName(),
                header.facilityType(),
                header.attemptedAt(),
                header.judgment(),
                header.judgmentReason(),
                header.gateCommand(),
                header.entryResult(),
                header.reviewStatus(),
                header.reviewResult(),
                header.reviewNote());

        List<ViolationDetailResponse.ActionItem> actions = violationRepository.findActions(violationId);

        return new ViolationDetailResponse(
                header.entryId(),
                header.displayPlateNo(),
                "NO_RECORD".equals(header.violationType()) ? "UNFULFILLED" : "NEEDS_CHECK",
                header.vehicleType(),
                header.registered(),
                latestDisinfection.map(ViolationRepository.LatestDisinfectionInfo::completedAt).orElse(null),
                certificateStatus,
                entryRecord,
                header.violationType(),
                actions);
    }

    @Transactional
    public ViolationActionResponse registerAction(FacilityAccess.Scope scope, long violationId,
            ViolationActionCreateRequest request) {
        String targetReviewStatus = ControlSupport.validateRequiredEnum(
                request.reviewStatus(), ACTION_REVIEW_STATUSES, "reviewStatus");
        String actionType = ControlSupport.validateRequiredEnum(request.actionType(), ACTION_TYPES, "actionType");
        String reviewResult = ControlSupport.validateOptionalEnum(
                request.reviewResult(), REVIEW_RESULTS, "reviewResult");
        if ("DONE".equals(targetReviewStatus) && reviewResult == null) {
            throw ControlSupport.invalidInput("검토 완료(DONE) 시 reviewResult는 필수입니다.");
        }
        String note = ControlSupport.trimToNull(request.note());

        ViolationRepository.LockedViolation locked = violationRepository.lockViolationForUpdate(violationId)
                .orElseThrow(() -> ControlSupport.notFound("방역 미이행 건을 찾을 수 없습니다."));
        scope.restrict(locked.facilityId());

        if (!isTransitionAllowed(locked.reviewStatus(), targetReviewStatus)) {
            throw ControlSupport.conflict("현재 검토 상태(" + locked.reviewStatus() + ")에서 "
                    + targetReviewStatus + " 상태로 변경할 수 없습니다.");
        }

        OffsetDateTime actedAt = clock.now();
        violationRepository.updateReviewState(
                violationId, targetReviewStatus, scope.userId(), actedAt, reviewResult, note);
        long actionId = violationRepository.insertAction(
                violationId, actedAt, scope.userId(), actionType, note, targetReviewStatus, reviewResult);
        String actorName = violationRepository.findUserName(scope.userId());

        // BE-17: 감사 이력 기록 시 민감정보(차량번호 원본 등)는 제외하고 비민감 식별자만 남긴다.
        log.info("violation_action_recorded actionId={} violationId={} actorId={} fromStatus={} toStatus={} "
                + "reviewResult={} actionType={}",
                actionId, violationId, scope.userId(), locked.reviewStatus(), targetReviewStatus,
                reviewResult, actionType);

        return new ViolationActionResponse(
                actionId,
                violationId,
                targetReviewStatus,
                reviewResult,
                actedAt,
                actorName);
    }

    static boolean isTransitionAllowed(String currentStatus, String targetStatus) {
        if ("PENDING".equals(currentStatus)) {
            return "IN_PROGRESS".equals(targetStatus) || "DONE".equals(targetStatus);
        }
        if ("IN_PROGRESS".equals(currentStatus)) {
            return "IN_PROGRESS".equals(targetStatus) || "DONE".equals(targetStatus);
        }
        return false;
    }
}
