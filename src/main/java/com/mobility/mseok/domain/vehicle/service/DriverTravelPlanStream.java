package com.mobility.mseok.domain.vehicle.service;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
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
public class DriverTravelPlanStream {

    private final Map<SseEmitter, Long> subscribers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor();

    public DriverTravelPlanStream() {
        heartbeat.scheduleAtFixedRate(this::sendHeartbeats, 25, 25, TimeUnit.SECONDS);
    }

    public SseEmitter subscribe(long driverId, Instant tokenExpiresAt) {
        long timeout = Math.max(1, Duration.between(Instant.now(), tokenExpiresAt).toMillis());
        SseEmitter emitter = new SseEmitter(timeout);
        emitter.onCompletion(() -> subscribers.remove(emitter));
        emitter.onError(error -> subscribers.remove(emitter));
        emitter.onTimeout(() -> close(emitter));
        subscribers.put(emitter, driverId);
        send(emitter, SseEmitter.event().name("connected").data(true, MediaType.APPLICATION_JSON));
        return emitter;
    }

    // 운행 변경이 커밋된 뒤 해당 운전자에게만 조회 신호를 전송한다.
    @TransactionalEventListener
    public void onTravelPlanChanged(TravelPlanChanged event) {
        sendToDriver(event.driverId(), "travel-plan-changed");
    }

    @TransactionalEventListener
    public void onCertificateIssued(CertificateIssued event) {
        sendToDriver(event.driverId(), "certificate-issued");
    }

    private void sendToDriver(long recipient, String eventName) {
        subscribers.forEach((emitter, driverId) -> {
            if (driverId == recipient) {
                send(emitter, SseEmitter.event().name(eventName).data(true, MediaType.APPLICATION_JSON));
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

    public record CertificateIssued(long driverId) {
    }

    public record TravelPlanChanged(long driverId) {
    }
}
