package com.mobility.mseok.domain.control.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.GpsTrackIngestRequest;
import com.mobility.mseok.domain.control.dto.GpsTrackIngestResponse;
import com.mobility.mseok.domain.control.repository.GpsTrackIngestRepository;
import com.mobility.mseok.domain.control.service.GpsRealtimeStream.GpsUpdated;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class GpsTrackIngestService {

    private final GpsTrackIngestRepository gpsTracks;
    private final ControlClock clock;
    private final ApplicationEventPublisher events;

    @Transactional
    public GpsTrackIngestResponse ingest(GpsTrackIngestRequest request) {
        OffsetDateTime receivedAt = clock.now().truncatedTo(ChronoUnit.MICROS);
        OffsetDateTime recordedAt = request.recordedAt().truncatedTo(ChronoUnit.MICROS);
        if (recordedAt.isAfter(receivedAt)) {
            throw ControlSupport.invalidInput("미래의 GPS 측정 기록은 등록할 수 없습니다.");
        }

        // 차량 단위로 잠근 뒤 같은 측정 기록의 재전송 여부를 확인한다.
        String status = gpsTracks.lockVehicleStatus(request.vehicleId());
        if (!"ACTIVE".equals(status)) {
            throw ControlSupport.conflict("활성 차량만 GPS 기록을 등록할 수 있습니다.");
        }

        Map<String, Object> params = Map.of(
                "vehicleId", request.vehicleId(),
                "latitude", request.latitude().setScale(6, RoundingMode.HALF_UP),
                "longitude", request.longitude().setScale(6, RoundingMode.HALF_UP),
                "recordedAt", recordedAt,
                "receivedAt", receivedAt);
        BigDecimal speedKmh = request.speedKmh() == null ? null : request.speedKmh().setScale(2, RoundingMode.HALF_UP);
        GpsTrackIngestResponse reading = gpsTracks.findSameReading(params).orElse(null);
        // 기존 좌표 기록에 속도가 빠졌다면 재전송으로 보완하고, 이미 측정된 값의 변경은 차단한다.
        if (reading == null) {
            reading = gpsTracks.insert(params, speedKmh);
        } else if (speedKmh != null && reading.speedKmh() == null) {
            reading = gpsTracks.fillMissingSpeed(reading.trackId(), speedKmh);
        } else {
            if (speedKmh != null && reading.speedKmh().compareTo(speedKmh) != 0) {
                throw ControlSupport.conflict("같은 GPS 측정 기록에 다른 속도가 이미 저장되었습니다.");
            }
            return reading;
        }
        if (gpsTracks.hasActivePlan(reading.vehicleId(), recordedAt)) {
            events.publishEvent(new GpsUpdated(reading.vehicleId()));
        }
        return reading;
    }
}
