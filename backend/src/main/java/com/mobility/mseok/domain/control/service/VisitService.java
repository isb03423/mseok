package com.mobility.mseok.domain.control.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminVisitListResponse;
import com.mobility.mseok.domain.control.dto.HubVisitListResponse;
import com.mobility.mseok.domain.control.repository.VisitRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess;

import lombok.RequiredArgsConstructor;

/**
 * 관할·거점 차량 출입 이력 조회 서비스(ADM-05, HUB-11).
 */
@Service
@RequiredArgsConstructor
public class VisitService {

    private static final Set<String> FACILITY_TYPES = Set.of(
            "DISINFECTION_HUB", "CHECKPOINT", "LIVESTOCK_FACILITY");
    private static final Set<String> DISINFECTION_STATUSES = Set.of("ALL", "CONFIRMED", "UNCONFIRMED");
    private static final String DEFAULT_SORT = "ve.attempted_at DESC, ve.entry_id DESC";
    private static final Map<String, String> SORT_WHITELIST = Map.of(
            "enteredAt,desc", "ve.attempted_at DESC, ve.entry_id DESC",
            "enteredAt,asc", "ve.attempted_at ASC, ve.entry_id ASC",
            "plateNumber,asc", "ve.plate_no ASC, ve.entry_id DESC",
            "plateNumber,desc", "ve.plate_no DESC, ve.entry_id DESC",
            "facilityName,asc", "f.facility_name ASC, ve.entry_id DESC",
            "facilityName,desc", "f.facility_name DESC, ve.entry_id DESC");

    private final VisitRepository visitRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true)
    public AdminVisitListResponse getAdminVisits(String from, String to, String facilityType, String region,
            String facilityName, String plateNumber, String disinfectionStatus,
            String sort, int page, int size) {
        long offset = PageInfo.offset(page, size);
        ControlSupport.TimeRange timeRange = ControlSupport.parseFlexibleTimeRange(from, to);
        String validatedFacilityType = ControlSupport.validateOptionalEnum(
                facilityType, FACILITY_TYPES, "facilityType");
        String trimmedRegion = ControlSupport.trimToNull(region);
        String trimmedFacilityName = ControlSupport.trimToNull(facilityName);
        String normalizedPlate = ControlSupport.normalizeSearchPlate(plateNumber);
        String validatedDisinfection = resolveOrDefault(
                disinfectionStatus, DISINFECTION_STATUSES, "ALL", "disinfectionStatus");
        String orderBy = ControlSupport.resolveSort(sort, SORT_WHITELIST, DEFAULT_SORT);

        LocalDate today = clock.today();
        OffsetDateTime todayStart = clock.startOfDay(today);
        OffsetDateTime tomorrowStart = clock.startOfDay(today.plusDays(1));
        OffsetDateTime yesterdayStart = clock.startOfDay(today.minusDays(1));

        VisitRepository.VisitSummaryCounts counts = visitRepository.findSummaryCounts(
                null, validatedFacilityType, trimmedRegion, todayStart, tomorrowStart, yesterdayStart);
        AdminVisitListResponse.Summary summary = new AdminVisitListResponse.Summary(
                counts.todayCount(),
                counts.todayCount() - counts.yesterdayCount(),
                counts.todayConfirmed(),
                counts.todayConfirmed() - counts.yesterdayConfirmed(),
                counts.todayUnconfirmed(),
                counts.todayUnconfirmed() - counts.yesterdayUnconfirmed(),
                counts.cumulativeCount());

        long total = visitRepository.countVisits(null, timeRange, validatedFacilityType, trimmedRegion,
                trimmedFacilityName, normalizedPlate, validatedDisinfection);
        List<AdminVisitListResponse.Item> items = total == 0
                ? List.of()
                : visitRepository.findVisits(null, timeRange, validatedFacilityType, trimmedRegion,
                        trimmedFacilityName, normalizedPlate, validatedDisinfection,
                        orderBy, offset, size);
        return new AdminVisitListResponse(summary, items, PageInfo.of(page, size, total));
    }

    @Transactional(readOnly = true)
    public HubVisitListResponse getHubVisits(FacilityAccess.Scope scope, Long requestedFacilityId,
            String from, String to, String facilityType, String region, String facilityName,
            String plateNumber, String disinfectionStatus, String sort, int page, int size) {
        long offset = PageInfo.offset(page, size);
        Long effectiveFacilityId = scope.restrict(requestedFacilityId);
        String validatedFacilityType = ControlSupport.validateOptionalEnum(facilityType, FACILITY_TYPES,
                "facilityType");
        String trimmedRegion = ControlSupport.trimToNull(region);
        String trimmedFacilityName = ControlSupport.trimToNull(facilityName);
        ControlSupport.TimeRange timeRange = ControlSupport.parseFlexibleTimeRange(from, to);
        String normalizedPlate = ControlSupport.normalizeSearchPlate(plateNumber);
        String validatedDisinfection = resolveOrDefault(
                disinfectionStatus, DISINFECTION_STATUSES, "ALL", "disinfectionStatus");
        String orderBy = ControlSupport.resolveSort(sort, SORT_WHITELIST, DEFAULT_SORT);

        LocalDate today = clock.today();
        OffsetDateTime todayStart = clock.startOfDay(today);
        OffsetDateTime tomorrowStart = clock.startOfDay(today.plusDays(1));
        OffsetDateTime yesterdayStart = clock.startOfDay(today.minusDays(1));

        VisitRepository.VisitSummaryCounts counts = visitRepository.findSummaryCounts(
                effectiveFacilityId, null, null, todayStart, tomorrowStart, yesterdayStart);
        HubVisitListResponse.Summary summary = new HubVisitListResponse.Summary(
                counts.todayCount(),
                counts.todayCount() - counts.yesterdayCount(),
                counts.todayConfirmed(),
                counts.todayUnconfirmed(),
                counts.cumulativeCount());

        // 조회 화면의 조건은 접근 가능한 시설 안에서만 결과를 좁힌다.
        long total = visitRepository.countVisits(effectiveFacilityId, timeRange, validatedFacilityType, trimmedRegion,
                trimmedFacilityName, normalizedPlate, validatedDisinfection);
        List<AdminVisitListResponse.Item> items = total == 0
                ? List.of()
                : visitRepository.findVisits(effectiveFacilityId, timeRange, validatedFacilityType, trimmedRegion,
                        trimmedFacilityName, normalizedPlate, validatedDisinfection,
                        orderBy, offset, size);
        return new HubVisitListResponse(summary, items, PageInfo.of(page, size, total));
    }

    private String resolveOrDefault(String raw, Set<String> allowed, String defaultValue, String fieldName) {
        String value = ControlSupport.validateOptionalEnum(raw, allowed, fieldName);
        return value == null ? defaultValue : value;
    }
}
