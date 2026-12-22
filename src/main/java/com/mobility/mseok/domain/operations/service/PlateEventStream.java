package com.mobility.mseok.domain.operations.service;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;

@Service
public class PlateEventStream {

    private final Map<SseEmitter, Optional<Long>> subscribers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor();

    public PlateEventStream() {
        heartbeat.scheduleAtFixedRate(this::sendHeartbeats, 25, 25, TimeUnit.SECONDS);
    }

    public SseEmitter subscribe(Long facilityId, Instant tokenExpiresAt) {
        long timeout = Math.max(1, Duration.between(Instant.now(), tokenExpiresAt).toMillis());
        SseEmitter emitter = new SseEmitter(timeout);
        emitter.onCompletion(() -> subscribers.remove(emitter));
        emitter.onError(error -> subscribers.remove(emitter));
        emitter.onTimeout(() -> close(emitter));
        subscribers.put(emitter, Optional.ofNullable(facilityId));
        send(emitter, SseEmitter.event().name("connected").data(true, MediaType.APPLICATION_JSON));
        return emitter;
    }

    // 커밋이 끝난 뒤 조회 신호만 전달하고 상세 데이터는 기존 시설 범위 조회 API에서 받습니다.
    @TransactionalEventListener
    public void onPlateEventStored(PlateEventStored event) {
        subscribers.forEach((emitter, facility) -> {
            if (facility.isEmpty() || facility.get().equals(event.facilityId())) {
                send(emitter, SseEmitter.event().name("plate-event").data(event, MediaType.APPLICATION_JSON));
            }
        });
    }

    private void sendHeartbeats() {
        subscribers.keySet().forEach(emitter -> send(emitter, SseEmitter.event().comment("heartbeat")));
    }

    private void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException exception) {
            close(emitter);
        }
    }

    private void close(SseEmitter emitter) {
        subscribers.remove(emitter);
        emitter.complete();
    }

    @PreDestroy
    void shutdown() {
        heartbeat.shutdownNow();
        subscribers.keySet().forEach(this::close);
    }

    public record PlateEventStored(long facilityId, long eventId, OffsetDateTime recognizedAt, String recognitionStatus,
            boolean hasPlate, boolean automatic) {
    }
}
