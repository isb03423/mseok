package com.mobility.mseok.domain.control.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminFacilityDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminFacilityListResponse;
import com.mobility.mseok.domain.control.dto.MafraFacilityRecord;
import com.mobility.mseok.domain.control.repository.AdminFacilityRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;

import lombok.RequiredArgsConstructor;

/**
 * 방역시설 현황 및 상세 조회 서비스(ADM-09, ADM-10).
 */
@Service
@RequiredArgsConstructor
public class AdminFacilityService {

    private static final Set<String> FACILITY_TYPES = Set.of("DISINFECTION_HUB", "CHECKPOINT");
    private static final Set<String> OPERATIONAL_STATUSES = Set.of("NORMAL", "INSPECTING", "STOPPED", "UNKNOWN");

    private final AdminFacilityRepository facilityRepository;
    private final ControlClock clock;
    private final MafraFacilityClient mafraFacilityClient;

    @Transactional(readOnly = true)
    public AdminFacilityListResponse getFacilities(String facilityType, String region, String keyword,
            String operationalStatus, int page, int size) {
        long offset = PageInfo.offset(page, size);
        String validatedType = ControlSupport.validateOptionalEnum(facilityType, FACILITY_TYPES, "facilityType");
        String validatedStatus = ControlSupport.validateOptionalEnum(
                operationalStatus, OPERATIONAL_STATUSES, "operationalStatus");
        String trimmedRegion = ControlSupport.trimToNull(region);
        String trimmedKeyword = ControlSupport.trimToNull(keyword);

        LocalDate today = clock.today();
        OffsetDateTime todayStart = clock.startOfDay(today);
        OffsetDateTime tomorrowStart = clock.startOfDay(today.plusDays(1));

        AdminFacilityRepository.FacilitySummaryCounts counts = facilityRepository.findSummaryCounts(
                validatedType, trimmedRegion, todayStart, tomorrowStart);
        AdminFacilityListResponse.Summary summary = new AdminFacilityListResponse.Summary(
                counts.totalCount(),
                counts.normalCount(),
                ControlSupport.calculateRate(counts.normalCount(),
                        counts.normalCount() + counts.inspectingCount() + counts.stoppedCount()),
                counts.inspectingCount(),
                counts.stoppedCount(),
                counts.todayProcessedCount());

        List<AdminFacilityListResponse.MapMarker> markers = facilityRepository.findMapMarkers(
                validatedType, trimmedRegion, trimmedKeyword, validatedStatus, todayStart, tomorrowStart);
        long total = facilityRepository.countFacilities(validatedType, trimmedRegion, trimmedKeyword, validatedStatus);
        List<AdminFacilityListResponse.Item> items = total == 0
                ? List.of()
                : facilityRepository.findFacilities(
                        validatedType, trimmedRegion, trimmedKeyword, validatedStatus,
                        todayStart, tomorrowStart, offset, size);
        return new AdminFacilityListResponse(summary, markers, items, PageInfo.of(page, size, total),
                facilityRepository.findLastSyncedAt(validatedType),
                facilityRepository.findCatalogProvinces(validatedType));
    }

    @Transactional
    public SyncResult syncFacilities(String facilityType) {
        String validatedType = ControlSupport.validateOptionalEnum(facilityType, FACILITY_TYPES, "facilityType");
        if (validatedType == null) {
            throw ControlSupport.invalidInput("동기화할 시설 유형을 선택해 주세요.");
        }
        FacilityType type = FacilityType.valueOf(validatedType);
        if (!facilityRepository.tryLockSync(type)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, "같은 시설 유형을 갱신하고 있습니다.");
        }

        // 전체 목록이 검증된 다음에만 새 시설을 저장하고 이전 시설의 목록 노출을 변경한다.
        List<MafraFacilityRecord> facilities = mafraFacilityClient.fetch(type);
        OffsetDateTime syncedAt = clock.now();
        facilityRepository.replaceMafraCatalog(type, facilities, syncedAt);
        return new SyncResult(facilities.size(), syncedAt);
    }

    @Transactional(readOnly = true)
    public AdminFacilityDetailResponse getFacilityDetail(long facilityId) {
        LocalDate today = clock.today();
        return facilityRepository.findFacilityDetail(
                facilityId, clock.startOfDay(today), clock.startOfDay(today.plusDays(1)))
                .orElseThrow(() -> ControlSupport.notFound("시설을 찾을 수 없습니다."));
    }

    public record SyncResult(int facilityCount, OffsetDateTime syncedAt) {
    }
}
