package com.mobility.mseok.domain.control.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminGpsRealtimeResponse;
import com.mobility.mseok.domain.control.dto.AdminGpsVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleGpsTracksResponse;
import com.mobility.mseok.domain.control.repository.AdminGpsRepository;
import com.mobility.mseok.domain.control.repository.AdminVehicleRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.global.response.PageInfo;

import lombok.RequiredArgsConstructor;

/**
 * 실시간 GPS 관제 및 이동 경로 조회 서비스(ADM-06~08).
 */
@Service
@RequiredArgsConstructor
public class AdminGpsService {

    public static final long NO_SIGNAL_THRESHOLD_MINUTES = 30L;
    private static final int MAX_SPEED_HOURS = 72;
    private static final double EARTH_RADIUS_KM = 6371.0088;
    private static final Set<String> GPS_STATUSES = Set.of("DRIVING", "STOPPED", "SUSPECTED", "NO_SIGNAL");

    private final AdminGpsRepository gpsRepository;
    private final AdminVehicleRepository vehicleRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true)
    public AdminGpsRealtimeResponse getRealtimeGps(List<String> rawStatuses, String plateNumber, String region,
            int page, int size) {
        long offset = PageInfo.offset(page, size);
        Set<String> validatedStatuses = parseStatuses(rawStatuses);
        String normalizedPlate = ControlSupport.normalizeSearchPlate(plateNumber);
        String trimmedRegion = ControlSupport.trimToNull(region);
        OffsetDateTime freshThreshold = clock.now().minusMinutes(NO_SIGNAL_THRESHOLD_MINUTES);

        AdminGpsRepository.RealtimeKpiCounts counts = gpsRepository.findRealtimeKpi(freshThreshold, trimmedRegion);

        OffsetDateTime previousTime = clock.now().minusDays(1);
        AdminGpsRepository.RealtimeKpiCounts previous = gpsRepository.findKpiAt(
                previousTime.minusMinutes(NO_SIGNAL_THRESHOLD_MINUTES), previousTime, trimmedRegion);
        Map<String, Long> differences = Map.of("receivingCount", counts.receivingCount() - previous.receivingCount(),
                "noSignalCount", counts.noSignalCount() - previous.noSignalCount(),
                "drivingCount", counts.drivingCount() - previous.drivingCount(),
                "stoppedCount", counts.stoppedCount() - previous.stoppedCount(),
                "suspectedCount", counts.suspectedCount() - previous.suspectedCount());
        AdminGpsRealtimeResponse.Kpi kpi = new AdminGpsRealtimeResponse.Kpi(
                counts.receivingCount(),
                ControlSupport.calculateRate(counts.receivingCount(), counts.totalCount()),
                counts.noSignalCount(),
                ControlSupport.calculateRate(counts.noSignalCount(), counts.totalCount()),
                counts.drivingCount(),
                counts.stoppedCount(),
                counts.suspectedCount(),
                differences);

        List<AdminGpsRealtimeResponse.MapMarker> markers = gpsRepository.findRealtimeMarkers(
                freshThreshold, validatedStatuses, normalizedPlate, trimmedRegion);
        long total = gpsRepository.countRealtimeItems(
                freshThreshold, validatedStatuses, normalizedPlate, trimmedRegion);
        List<AdminGpsRealtimeResponse.Item> items = total == 0
                ? List.of()
                : gpsRepository.findRealtimeItems(
                        freshThreshold, validatedStatuses, normalizedPlate, trimmedRegion, offset, size);
        return new AdminGpsRealtimeResponse(kpi, markers, items, PageInfo.of(page, size, total));
    }

    @Transactional(readOnly = true)
    public AdminGpsVehicleDetailResponse getRealtimeVehicleDetail(long vehicleId, int hours) {
        if (hours < 1 || hours > MAX_SPEED_HOURS) {
            throw ControlSupport.invalidInput("조회 시간(hours)은 1~72 사이여야 합니다.");
        }
        OffsetDateTime now = clock.now();
        OffsetDateTime freshThreshold = now.minusMinutes(NO_SIGNAL_THRESHOLD_MINUTES);

        AdminGpsRepository.VehicleRealtimeRow state = gpsRepository
                .findVehicleRealtimeState(vehicleId, freshThreshold, true)
                .orElseThrow(() -> ControlSupport.notFound("운행 중인 차량을 찾을 수 없습니다."));

        AdminVehicleDetailResponse.RecentDisinfection latestDisinfection = vehicleRepository
                .findRecentDisinfection(vehicleId, null)
                .orElse(null);
        AdminVehicleDetailResponse.RecentEntry latestEntry = vehicleRepository
                .findRecentEntry(vehicleId, null)
                .orElse(null);
        OffsetDateTime trendStart = now.minusHours(hours);
        if (state.startedAt().isAfter(trendStart)) {
            trendStart = state.startedAt();
        }
        List<AdminGpsVehicleDetailResponse.SpeedPoint> speedTrend = gpsRepository.findSpeedTrend(
                vehicleId, trendStart, now);

        return new AdminGpsVehicleDetailResponse(
                state.vehicleId(),
                state.plateNo(),
                state.drivingStatus(),
                state.lastReceivedAt(),
                state.vehicleType(),
                state.gpsStatus(),
                state.region(),
                state.currentSpeedKmh(),
                state.latitude(),
                state.longitude(),
                latestDisinfection,
                latestEntry,
                latestDisinfection == null ? null : latestDisinfection.certificateNo(),
                speedTrend, state.routeFrom(), state.routeTo(), state.startedAt());
    }

    @Transactional(readOnly = true)
    public AdminVehicleGpsTracksResponse getVehicleGpsTracks(long vehicleId, String from, String to, String region) {
        AdminGpsRepository.VehicleRealtimeRow state = gpsRepository
                .findVehicleRealtimeState(vehicleId, clock.now().minusMinutes(NO_SIGNAL_THRESHOLD_MINUTES), false)
                .orElseThrow(() -> ControlSupport.notFound("차량을 찾을 수 없습니다."));

        ControlSupport.TimeRange timeRange = ControlSupport.parseFlexibleTimeRange(from, to);
        if (timeRange.start() == null && timeRange.end() == null) {
            LocalDate today = clock.today();
            timeRange = new ControlSupport.TimeRange(
                    clock.startOfDay(today), clock.startOfDay(today.plusDays(1)), true);
        }
        String trimmedRegion = ControlSupport.trimToNull(region);

        // GPS 좌표는 조회 기간으로 가져오고 방역 이행 여부는 시설 출입 기록을 기준으로 계산한다.
        List<AdminVehicleGpsTracksResponse.Coordinate> coordinates = gpsRepository.findTrackCoordinates(
                vehicleId, timeRange);
        List<AdminGpsRepository.RouteEventRow> eventRows = gpsRepository.findRouteEvents(
                vehicleId, timeRange, trimmedRegion);
        if (coordinates.size() > 10000 || eventRows.size() > 10000) {
            throw ControlSupport.invalidInput("이동 경로 조회 기간을 줄여 주세요.");
        }

        double totalDistanceKm = calculateTotalDistanceKm(coordinates);
        long totalDurationMin = calculateTotalDurationMinutes(coordinates);
        long visitedFacilityCount = eventRows.stream().map(AdminGpsRepository.RouteEventRow::facilityId)
                .distinct().count();
        boolean hasViolation = eventRows.stream().anyMatch(e -> !"FULFILLED".equals(e.judgment()));
        String biosecurityStatus = eventRows.isEmpty() ? "NONE" : (hasViolation ? "SUSPECTED" : "FULFILLED");
        String origin = eventRows.isEmpty() ? null : eventRows.getFirst().facilityName();
        String destination = eventRows.isEmpty() ? null : eventRows.getLast().facilityName();
        int stopoverCount = Math.max(0, eventRows.size() - 2);
        String statusMessage = switch (biosecurityStatus) {
            case "FULFILLED" -> "모든 방문 시설의 방역 이행이 확인되었습니다.";
            case "SUSPECTED" -> "방역 미이행 또는 확인 필요 이력이 포함되어 있습니다.";
            default -> "조회 기간 내 시설 출입 이력이 없습니다.";
        };

        List<AdminVehicleGpsTracksResponse.RouteEvent> events = new ArrayList<>(eventRows.size());
        for (int i = 0; i < eventRows.size(); i++) {
            AdminGpsRepository.RouteEventRow row = eventRows.get(i);
            String eventType = "CHECKPOINT".equals(row.facilityType()) ? "통과" : "시설 방문";
            events.add(new AdminVehicleGpsTracksResponse.RouteEvent(
                    i + 1,
                    row.occurredAt(),
                    eventType,
                    row.facilityName(),
                    row.judgment() + " (" + row.judgmentReason() + ")",
                    row.biosecurityLinked(),
                    row.latitude(),
                    row.longitude()));
        }

        return new AdminVehicleGpsTracksResponse(
                new AdminVehicleGpsTracksResponse.Summary(
                        totalDistanceKm,
                        totalDurationMin,
                        visitedFacilityCount,
                        biosecurityStatus,
                        origin,
                        destination,
                        stopoverCount,
                        statusMessage),
                new AdminVehicleGpsTracksResponse.VehicleInfo(
                        state.vehicleId(),
                        state.plateNo(),
                        state.vehicleType(),
                        state.vehicleStatus(),
                        state.region()),
                coordinates,
                events);
    }

    private Set<String> parseStatuses(List<String> rawStatuses) {
        if (rawStatuses == null || rawStatuses.isEmpty()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String item : rawStatuses) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String token : item.split(",")) {
                String validated = ControlSupport.validateOptionalEnum(token, GPS_STATUSES, "statuses");
                if (validated != null) {
                    result.add(validated);
                }
            }
        }
        return result;
    }

    static double calculateTotalDistanceKm(List<AdminVehicleGpsTracksResponse.Coordinate> coordinates) {
        if (coordinates.size() < 2) {
            return 0.0;
        }
        double totalKm = 0.0;
        for (int i = 1; i < coordinates.size(); i++) {
            AdminVehicleGpsTracksResponse.Coordinate prev = coordinates.get(i - 1);
            AdminVehicleGpsTracksResponse.Coordinate curr = coordinates.get(i);
            if (prev.latitude() == null || prev.longitude() == null
                    || curr.latitude() == null || curr.longitude() == null) {
                continue;
            }
            totalKm += haversineKm(
                    prev.latitude().doubleValue(), prev.longitude().doubleValue(),
                    curr.latitude().doubleValue(), curr.longitude().doubleValue());
        }
        return ControlSupport.round2(totalKm);
    }

    private static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double radLat1 = Math.toRadians(lat1);
        double radLat2 = Math.toRadians(lat2);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(radLat1) * Math.cos(radLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_KM * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static long calculateTotalDurationMinutes(List<AdminVehicleGpsTracksResponse.Coordinate> coordinates) {
        if (coordinates.size() < 2) {
            return 0L;
        }
        OffsetDateTime first = coordinates.getFirst().recordedAt();
        OffsetDateTime last = coordinates.getLast().recordedAt();
        if (first == null || last == null || last.isBefore(first)) {
            return 0L;
        }
        return Duration.between(first, last).toMinutes();
    }
}
