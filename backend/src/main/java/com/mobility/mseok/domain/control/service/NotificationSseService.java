package com.mobility.mseok.domain.control.service;

import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.repository.NotificationRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.global.security.FacilityAccess;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * 관리자 헤더 알림의 SSE 연결 관리, 권한 범위 필터링, Last-Event-ID 누락 복구를 담당한다.
 */
@Slf4j
@Service
public class NotificationSseService {

    static final int MAX_REPLAY_LIMIT = 50;
    static final int MAX_CONNECTIONS_PER_USER = 10;

    private final NotificationRepository notificationRepository;
    private final ControlClock clock;
    private final long timeoutMillis;
    private final LongFunction<SseEmitter> emitterFactory;
    private final Map<String, SseSubscription> subscriptions = new ConcurrentHashMap<>();
    private final ScheduledExecutorService heartbeatScheduler;

    @Autowired
    public NotificationSseService(
            NotificationRepository notificationRepository,
            ControlClock clock,
            @Value("${app.sse.timeout:30m}") Duration timeout,
            @Value("${app.sse.heartbeat-interval:25s}") Duration heartbeatInterval) {
        this(notificationRepository, clock, timeout, heartbeatInterval, SseEmitter::new);
    }

    NotificationSseService(
            NotificationRepository notificationRepository,
            ControlClock clock,
            Duration timeout,
            Duration heartbeatInterval,
            LongFunction<SseEmitter> emitterFactory) {
        this.notificationRepository = notificationRepository;
        this.clock = clock;
        this.timeoutMillis = Math.max(1_000L, timeout.toMillis());
        this.emitterFactory = emitterFactory;
        if (heartbeatInterval.isPositive()) {
            this.heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "notification-sse-heartbeat");
                thread.setDaemon(true);
                return thread;
            });
            long intervalMillis = heartbeatInterval.toMillis();
            this.heartbeatScheduler.scheduleAtFixedRate(
                    this::sendHeartbeats, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
        } else {
            this.heartbeatScheduler = null;
        }
    }

    /**
     * 로그인한 관리자의 권한 범위에 맞는 알림 SSE 스트림을 연다.
     * 재연결 시 Last-Event-ID 헤더가 전달되면 그 이후 누락된 알림을 순서대로 재전송한다.
     */
    public SseEmitter subscribe(FacilityAccess.Scope scope, String lastEventIdHeader) {
        SseEmitter emitter = emitterFactory.apply(timeoutMillis);
        String connectionId = UUID.randomUUID().toString();
        SseSubscription subscription = new SseSubscription(connectionId, scope, emitter, System.nanoTime());

        emitter.onCompletion(() -> subscriptions.remove(connectionId, subscription));
        emitter.onTimeout(() -> {
            subscriptions.remove(connectionId, subscription);
            emitter.complete();
        });
        emitter.onError(ex -> subscriptions.remove(connectionId, subscription));

        // 초기 조회와 재전송 사이에 커밋된 이벤트를 놓치지 않도록 먼저 구독을 등록하고 버퍼링한다.
        subscriptions.put(connectionId, subscription);
        evictExcessConnections(scope.userId());

        try {
            long unreadCount = notificationRepository.countUnreadInScope(scope.userId(), scope.facilityId());
            Long lastEventId = parseLastEventId(lastEventIdHeader);
            List<NotificationListResponse.Item> missed = lastEventId == null
                    ? List.of()
                    : notificationRepository.findNotificationsAfter(
                            scope.userId(), scope.facilityId(), lastEventId, MAX_REPLAY_LIMIT + 1);

            subscription.initialize(clock.now(), unreadCount, lastEventId, missed);
        } catch (IOException | IllegalStateException ex) {
            removeAndComplete(subscription);
        } catch (RuntimeException ex) {
            subscriptions.remove(connectionId, subscription);
            throw ex;
        }
        return emitter;
    }

    /**
     * DB 트랜잭션이 커밋된 뒤에만 구독자에게 신규 알림을 전송해 롤백된 알림이 노출되지 않게 한다(BE-15).
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationCreated(NotificationCreatedEvent event) {
        for (SseSubscription subscription : subscriptions.values()) {
            if (!subscription.matchesFacility(event.facilityId())) {
                continue;
            }
            if (!subscription.deliver(event.item())) {
                removeAndComplete(subscription);
            }
        }
    }

    void sendHeartbeats() {
        for (SseSubscription subscription : subscriptions.values()) {
            if (!subscription.sendHeartbeat()) {
                removeAndComplete(subscription);
            }
        }
    }

    int activeConnectionCount() {
        return subscriptions.size();
    }

    @PreDestroy
    void shutdown() {
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdownNow();
        }
        for (SseSubscription subscription : subscriptions.values()) {
            removeAndComplete(subscription);
        }
    }

    private void evictExcessConnections(long userId) {
        List<SseSubscription> userSubscriptions = subscriptions.values().stream()
                .filter(subscription -> subscription.scope.userId() == userId)
                .sorted(Comparator.comparingLong(SseSubscription::createdOrder))
                .toList();
        int overflow = userSubscriptions.size() - MAX_CONNECTIONS_PER_USER;
        for (int i = 0; i < overflow; i++) {
            removeAndComplete(userSubscriptions.get(i));
        }
    }

    private void removeAndComplete(SseSubscription subscription) {
        if (subscriptions.remove(subscription.connectionId, subscription)) {
            try {
                subscription.emitter.complete();
            } catch (IllegalStateException ex) {
                log.debug("SSE 연결 종료 중 이미 닫힌 상태: {}", subscription.connectionId);
            }
        }
    }

    static Long parseLastEventId(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            long parsed = Long.parseLong(header.trim());
            return parsed >= 0 ? parsed : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public record ConnectedPayload(OffsetDateTime connectedAt, long unreadCount) {
    }

    public record ResyncPayload(String reason, long unreadCount) {
    }

    private static final class SseSubscription {

        private final String connectionId;
        private final FacilityAccess.Scope scope;
        private final SseEmitter emitter;
        private final long createdOrder;
        private final List<NotificationListResponse.Item> pendingLiveEvents = new ArrayList<>();
        private boolean ready;
        private long lastSentId;

        private SseSubscription(String connectionId, FacilityAccess.Scope scope, SseEmitter emitter,
                long createdOrder) {
            this.connectionId = connectionId;
            this.scope = scope;
            this.emitter = emitter;
            this.createdOrder = createdOrder;
        }

        private long createdOrder() {
            return createdOrder;
        }

        private boolean matchesFacility(Long eventFacilityId) {
            if (scope.facilityId() == null) {
                return true;
            }
            return eventFacilityId != null && scope.facilityId().equals(eventFacilityId);
        }

        private synchronized void initialize(OffsetDateTime connectedAt, long unreadCount, Long lastEventId,
                List<NotificationListResponse.Item> missed) throws IOException {
            lastSentId = lastEventId == null ? 0L : lastEventId;
            boolean willReplay = missed.size() <= MAX_REPLAY_LIMIT;
            long replayedUnread = willReplay
                    ? missed.stream().filter(item -> !item.isRead()).count()
                    : 0L;
            long initialUnreadCount = Math.max(0L, unreadCount - replayedUnread);

            emitter.send(SseEmitter.event()
                    .name("connected")
                    .data(new ConnectedPayload(connectedAt, initialUnreadCount), MediaType.APPLICATION_JSON));

            if (!willReplay) {
                emitter.send(SseEmitter.event()
                        .name("resync")
                        .data(new ResyncPayload("TOO_MANY_MISSED", unreadCount), MediaType.APPLICATION_JSON));
                lastSentId = missed.get(missed.size() - 1).notificationId();
            } else {
                for (NotificationListResponse.Item item : missed) {
                    sendNotification(item);
                }
            }

            // 초기 조회 중 도착한 실시간 이벤트를 중복 없이 이어서 전송한다.
            for (NotificationListResponse.Item buffered : pendingLiveEvents) {
                if (buffered.notificationId() > lastSentId) {
                    sendNotification(buffered);
                }
            }
            pendingLiveEvents.clear();
            ready = true;
        }

        private synchronized boolean deliver(NotificationListResponse.Item item) {
            if (!ready) {
                pendingLiveEvents.add(item);
                return true;
            }
            if (item.notificationId() <= lastSentId) {
                return true;
            }
            try {
                sendNotification(item);
                return true;
            } catch (IOException | IllegalStateException ex) {
                return false;
            }
        }

        private synchronized boolean sendHeartbeat() {
            if (!ready) {
                return true;
            }
            try {
                emitter.send(SseEmitter.event().comment("heartbeat"));
                return true;
            } catch (IOException | IllegalStateException ex) {
                return false;
            }
        }

        private void sendNotification(NotificationListResponse.Item item) throws IOException {
            emitter.send(SseEmitter.event()
                    .id(String.valueOf(item.notificationId()))
                    .name("notification")
                    .data(item, MediaType.APPLICATION_JSON));
            lastSentId = Math.max(lastSentId, item.notificationId());
        }
    }
}
