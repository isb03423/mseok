package com.mobility.mseok.domain.control.service;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class GpsRealtimeStream {

    private final Set<SseEmitter> subscribers = ConcurrentHashMap.newKeySet();

    public SseEmitter subscribe(Instant tokenExpiresAt) {
        long timeout = Math.max(1, Duration.between(Instant.now(), tokenExpiresAt).toMillis());
        SseEmitter emitter = new SseEmitter(timeout);
        emitter.onCompletion(() -> subscribers.remove(emitter));
        emitter.onError(error -> subscribers.remove(emitter));
        emitter.onTimeout(() -> close(emitter));
        subscribers.add(emitter);
        send(emitter, "connected", true);
        return emitter;
    }

    // 커밋 전에는 화면에서 조회해도 이전 GPS 기록이 나오므로 커밋 이후에 차량 ID만 전송한다.
    @TransactionalEventListener
    public void onGpsUpdated(GpsUpdated event) {
        for (SseEmitter emitter : subscribers) {
            send(emitter, "gps-updated", event);
        }
    }

    private void send(SseEmitter emitter, String name, Object data) {
        try {
            emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException exception) {
            close(emitter);
        }
    }

    private void close(SseEmitter emitter) {
        subscribers.remove(emitter);
        emitter.complete();
    }

    public record GpsUpdated(long vehicleId) {
    }
}
