package com.mobility.mseok.domain.control.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminGpsRealtimeResponse;
import com.mobility.mseok.domain.control.dto.AdminGpsVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminRouteVehicleListResponse;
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
    public AdminRouteVehicleListResponse getRouteVehicles(String from, String to, String region, String plateNumber,
            int page, int size) {
        long offset = PageInfo.offset(page, size);
        ControlSupport.TimeRange range = routeTimeRange(from, to);
        String trimmedRegion = ControlSupport.trimToNull(region);
        String plate = ControlSupport.normalizeSearchPlate(plateNumber);
        long total = gpsRepository.countRouteVehicles(range, trimmedRegion, plate);
        List<AdminRouteVehicleListResponse.Item> items = total == 0
                ? List.of()
                : gpsRepository.findRouteVehicles(range, trimmedRegion, plate, offset, size);
        return new AdminRouteVehicleListResponse(items, PageInfo.of(page, size, total));
    }

    @Transactional(readOnly = true)
    public AdminVehicleGpsTracksResponse getVehicleGpsTracks(long vehicleId, String from, String to, String region) {
        AdminGpsRepository.VehicleRealtimeRow state = gpsRepository
                .findVehicleRealtimeState(vehicleId, clock.now().minusMinutes(NO_SIGNAL_THRESHOLD_MINUTES), false)
                .orElseThrow(() -> ControlSupport.notFound("차량을 찾을 수 없습니다."));

        ControlSupport.TimeRange timeRange = routeTimeRange(from, to);
        String trimmedRegion = ControlSupport.trimToNull(region);

        // 방문 지역은 차량 선택 기준이며 선택 차량의 해당 기간 경로는 전체를 반환한다.
        boolean matchesRegion = trimmedRegion == null
                || gpsRepository.matchesRouteRegion(vehicleId, timeRange, trimmedRegion);
        List<AdminVehicleGpsTracksResponse.Coordinate> coordinates = matchesRegion
                ? gpsRepository.findTrackCoordinates(vehicleId, timeRange)
                : List.of();
        List<AdminGpsRepository.RouteEventRow> eventRows = matchesRegion
                ? gpsRepository.findRouteEvents(vehicleId, timeRange, null)
                : List.of();
        List<AdminVehicleGpsTracksResponse.TripGps> trips = matchesRegion
                ? gpsRepository.findTripGpsBounds(vehicleId, timeRange)
                : List.of();
        if (coordinates.size() > 10000 || eventRows.size() > 10000 || trips.size() > 10000) {
            throw ControlSupport.invalidInput("이동 경로 조회 기간을 줄여 주세요.");
        }
        coordinates = fillMissingTripCoordinates(coordinates, eventRows);

        double totalDistanceKm = calculateTotalDistanceKm(coordinates);
        long totalDurationMin = calculateTotalDurationMinutes(coordinates);
        long visitedFacilityCount = eventRows.stream().map(AdminGpsRepository.RouteEventRow::facilityId)
                .distinct().count();
        boolean hasViolation = eventRows.stream().anyMatch(e -> e.violationType() != null);
        List<AdminGpsRepository.RouteEventRow> farmEntries = eventRows.stream()
                .filter(e -> "LIVESTOCK_FACILITY".equals(e.facilityType()) && "FARM".equals(e.facilitySubtype())
                        && "ENTERED".equals(e.entryResult()))
                .toList();
        boolean allFarmEntriesFulfilled = !farmEntries.isEmpty()
                && farmEntries.stream().allMatch(e -> "FULFILLED".equals(e.judgment()));
        String biosecurityStatus = hasViolation ? "SUSPECTED" : allFarmEntriesFulfilled ? "FULFILLED" : "NONE";
        boolean hasTripEvent = eventRows.stream()
                .anyMatch(e -> "DEPARTURE".equals(e.eventCode()) || "ARRIVAL".equals(e.eventCode()));
        String origin = hasTripEvent
                ? eventRows.stream().filter(e -> "DEPARTURE".equals(e.eventCode()))
                        .map(AdminGpsRepository.RouteEventRow::facilityName).findFirst().orElse(null)
                : eventRows.isEmpty() ? null : eventRows.getFirst().facilityName();
        String destination = hasTripEvent
                ? eventRows.reversed().stream().filter(e -> "ARRIVAL".equals(e.eventCode()))
                        .map(AdminGpsRepository.RouteEventRow::facilityName).findFirst().orElse(null)
                : eventRows.isEmpty() ? null : eventRows.getLast().facilityName();
        int stopoverCount = Math.max(0, eventRows.size() - 2);
        String statusMessage = switch (biosecurityStatus) {
            case "FULFILLED" -> "농가 진입 시 방역 이행이 확인되었습니다.";
            case "SUSPECTED" -> "농가 방역 미이행 탐지 이력이 포함되어 있습니다.";
            default -> "조회 기간 내 방역 이행이 확인된 농가 진입 또는 미이행 탐지 기록이 없습니다.";
        };

        List<AdminVehicleGpsTracksResponse.RouteEvent> events = new ArrayList<>(eventRows.size());
        for (int i = 0; i < eventRows.size(); i++) {
            AdminGpsRepository.RouteEventRow row = eventRows.get(i);
            String eventType = switch (row.eventCode()) {
                case "DEPARTURE" -> "이동 시작";
                case "ARRIVAL" -> "도착";
                case "PASS" -> "통과";
                default -> "시설 방문";
            };
            events.add(new AdminVehicleGpsTracksResponse.RouteEvent(
                    i + 1,
                    row.occurredAt(),
                    eventType,
                    row.facilityName(),
                    row.judgment() + " (" + row.judgmentReason() + ")",
                    row.biosecurityLinked(),
                    row.latitude(),
                    row.longitude(), row.entryId(), row.facilityId(), row.planId(), row.eventCode(),
                    row.violationType(), row.entryResult(), row.disinfectionId()));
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
                events,
                trips);
    }

    private ControlSupport.TimeRange routeTimeRange(String from, String to) {
        ControlSupport.TimeRange range = ControlSupport.parseFlexibleTimeRange(from, to);
        if (range.start() != null || range.end() != null) {
            return range;
        }
        LocalDate today = clock.today();
        return new ControlSupport.TimeRange(clock.startOfDay(today), clock.startOfDay(today.plusDays(1)), true);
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

    // shortcut: GPS 단말 미연동 운행은 방문 시설 좌표로 이동 경로를 대체한다. 모든 차량에 GPS가 연동되면 제거한다.
    static List<AdminVehicleGpsTracksResponse.Coordinate> fillMissingTripCoordinates(
            List<AdminVehicleGpsTracksResponse.Coordinate> coordinates,
            List<AdminGpsRepository.RouteEventRow> eventRows) {
        Set<Long> plansWithGps = coordinates.stream()
                .map(AdminVehicleGpsTracksResponse.Coordinate::planId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<AdminVehicleGpsTracksResponse.Coordinate> fallback = eventRows.stream()
                .filter(row -> row.planId() != null && !plansWithGps.contains(row.planId())
                        && row.latitude() != null && row.longitude() != null)
                .map(row -> new AdminVehicleGpsTracksResponse.Coordinate(
                        row.latitude(), row.longitude(), row.occurredAt(), null, row.planId(), false))
                .toList();
        if (fallback.isEmpty()) {
            return coordinates;
        }
        if (coordinates.isEmpty()) {
            return fallback;
        }
        List<AdminVehicleGpsTracksResponse.Coordinate> merged = new ArrayList<>(coordinates.size() + fallback.size());
        merged.addAll(coordinates);
        merged.addAll(fallback);
        merged.sort(Comparator.comparing(AdminVehicleGpsTracksResponse.Coordinate::recordedAt,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return merged;
    }

    static double calculateTotalDistanceKm(List<AdminVehicleGpsTracksResponse.Coordinate> coordinates) {
        if (coordinates.size() < 2) {
            return 0.0;
        }
        double totalKm = 0.0;
        for (int i = 1; i < coordinates.size(); i++) {
            AdminVehicleGpsTracksResponse.Coordinate prev = coordinates.get(i - 1);
            AdminVehicleGpsTracksResponse.Coordinate curr = coordinates.get(i);
            if (!Objects.equals(prev.planId(), curr.planId()) || prev.latitude() == null || prev.longitude() == null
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
        Duration duration = Duration.ZERO;
        for (int i = 1; i < coordinates.size(); i++) {
            AdminVehicleGpsTracksResponse.Coordinate previous = coordinates.get(i - 1);
            AdminVehicleGpsTracksResponse.Coordinate current = coordinates.get(i);
            if (Objects.equals(previous.planId(), current.planId()) && previous.recordedAt() != null
                    && current.recordedAt() != null && !current.recordedAt().isBefore(previous.recordedAt())) {
                duration = duration.plus(Duration.between(previous.recordedAt(), current.recordedAt()));
            }
        }
        return duration.toMinutes();
    }
}
