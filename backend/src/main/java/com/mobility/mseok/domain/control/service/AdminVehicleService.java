package com.mobility.mseok.domain.control.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleListResponse;
import com.mobility.mseok.domain.control.dto.VehicleVisitListResponse;
import com.mobility.mseok.domain.control.repository.AdminVehicleRepository;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.vehicle.enums.VehicleClass;
import com.mobility.mseok.domain.vehicle.enums.VehicleStatus;
import com.mobility.mseok.domain.vehicle.enums.VehicleType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess;

import lombok.RequiredArgsConstructor;

/**
 * 등록 차량 목록·상세 및 차량별 출입 이력 서비스(ADM-02~04).
 */
@Service
@RequiredArgsConstructor
public class AdminVehicleService {

    private static final Set<String> VEHICLE_TYPES = Arrays.stream(VehicleType.values())
            .map(Enum::name)
            .collect(Collectors.toUnmodifiableSet());
    private static final Set<String> VEHICLE_STATUSES = Arrays.stream(VehicleStatus.values())
            .map(Enum::name)
            .collect(Collectors.toUnmodifiableSet());
    private static final String DEFAULT_SORT = "v.registered_at DESC, v.vehicle_id DESC";
    private static final Map<String, String> SORT_WHITELIST = Map.of(
            "registeredAt,desc", "v.registered_at DESC, v.vehicle_id DESC",
            "registeredAt,asc", "v.registered_at ASC, v.vehicle_id ASC",
            "plateNumber,asc", "v.plate_no ASC, v.vehicle_id ASC",
            "plateNumber,desc", "v.plate_no DESC, v.vehicle_id DESC",
            "status,asc", "v.status ASC, v.vehicle_id DESC",
            "status,desc", "v.status DESC, v.vehicle_id DESC");

    private final AdminVehicleRepository vehicleRepository;

    @Transactional(readOnly = true)
    public AdminVehicleListResponse getVehicles(FacilityAccess.Scope scope, String region, String vehicleClass,
            String vehicleType, String status, Boolean gpsEquipped, String plateNumber, String registeredFrom,
            String registeredTo, String sort, int page, int size) {
        long offset = PageInfo.offset(page, size);
        String trimmedRegion = ControlSupport.trimToNull(region);
        String validatedType = ControlSupport.validateOptionalEnum(vehicleType, VEHICLE_TYPES, "vehicleType");
        String validatedStatus = ControlSupport.validateOptionalEnum(status, VEHICLE_STATUSES, "status");
        String normalizedPlate = ControlSupport.normalizeSearchPlate(plateNumber);
        ControlSupport.TimeRange registeredRange = ControlSupport.parseFlexibleTimeRange(registeredFrom, registeredTo);
        String orderBy = ControlSupport.resolveSort(sort, SORT_WHITELIST, DEFAULT_SORT);

        AdminVehicleRepository.VehicleSummaryCounts counts = vehicleRepository.findSummaryCounts(
                scope.facilityId(), trimmedRegion);
        AdminVehicleListResponse.Summary summary = new AdminVehicleListResponse.Summary(
                counts.totalCount(),
                counts.activeCount(),
                ControlSupport.calculateRate(counts.activeCount(), counts.totalCount()),
                counts.gpsEquippedCount(),
                ControlSupport.calculateRate(counts.gpsEquippedCount(), counts.totalCount()),
                counts.needsCheckCount(),
                ControlSupport.calculateRate(counts.needsCheckCount(), counts.totalCount()));

        String category = VehicleClass.normalizeCode(ControlSupport.trimToNull(vehicleClass));
        long total = vehicleRepository.countVehicles(
                scope.facilityId(), trimmedRegion, category, validatedType, validatedStatus,
                gpsEquipped, normalizedPlate, registeredRange);
        List<AdminVehicleListResponse.Item> items = total == 0
                ? List.of()
                : vehicleRepository.findVehicles(
                        scope.facilityId(), trimmedRegion, category, validatedType, validatedStatus,
                        gpsEquipped, normalizedPlate, registeredRange, orderBy, offset, size);
        return new AdminVehicleListResponse(summary, items, PageInfo.of(page, size, total),
                vehicleRepository.findVehicleClasses(scope.facilityId()));
    }

    @Transactional(readOnly = true)
    public AdminVehicleDetailResponse getVehicleDetail(FacilityAccess.Scope scope, long vehicleId) {
        AdminVehicleRepository.VehicleDetailRow detail = vehicleRepository.findVehicleDetail(vehicleId)
                .orElseThrow(() -> ControlSupport.notFound("차량을 찾을 수 없습니다."));

        boolean isHubAdmin = scope.facilityId() != null;
        if (isHubAdmin && !vehicleRepository.isVehicleAccessibleByFacility(vehicleId, scope.facilityId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        // HUB_ADMIN은 소유자 이름도 마스킹하고, 양쪽 역할 모두 전화번호는 마스킹한다.
        String ownerName = isHubAdmin ? ControlSupport.maskName(detail.ownerName()) : detail.ownerName();
        String maskedPhone = ControlSupport.maskPhone(detail.ownerPhone());

        AdminVehicleDetailResponse.RecentEntry recentEntry = vehicleRepository
                .findRecentEntry(vehicleId, scope.facilityId())
                .orElse(null);
        AdminVehicleDetailResponse.RecentDisinfection recentDisinfection = vehicleRepository
                .findRecentDisinfection(vehicleId, scope.facilityId())
                .orElse(null);

        return new AdminVehicleDetailResponse(
                detail.vehicleId(),
                detail.plateNo(),
                detail.status(),
                detail.vehicleClass(),
                detail.vehicleType(),
                detail.region(),
                detail.registeredAt(),
                detail.gpsLastReceivedAt() != null,
                detail.gpsLastReceivedAt(),
                ownerName,
                maskedPhone,
                recentEntry,
                recentDisinfection);
    }

    @Transactional(readOnly = true)
    public VehicleVisitListResponse getVehicleVisits(FacilityAccess.Scope scope, long vehicleId,
            String from, String to, int page, int size) {
        long offset = PageInfo.offset(page, size);
        ControlSupport.TimeRange timeRange = ControlSupport.parseFlexibleTimeRange(from, to);

        if (!vehicleRepository.existsVehicle(vehicleId)) {
            throw ControlSupport.notFound("차량을 찾을 수 없습니다.");
        }
        if (scope.facilityId() != null
                && !vehicleRepository.isVehicleAccessibleByFacility(vehicleId, scope.facilityId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        long total = vehicleRepository.countVehicleVisits(vehicleId, scope.facilityId(), timeRange);
        List<VehicleVisitListResponse.Item> items = total == 0
                ? List.of()
                : vehicleRepository.findVehicleVisits(vehicleId, scope.facilityId(), timeRange, offset, size);
        return new VehicleVisitListResponse(items, PageInfo.of(page, size, total));
    }
}
