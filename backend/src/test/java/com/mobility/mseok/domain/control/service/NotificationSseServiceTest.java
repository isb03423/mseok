package com.mobility.mseok.domain.control.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.repository.NotificationRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.NotificationAudience;
import com.mobility.mseok.global.security.FacilityAccess;

/**
 * 알림 SSE 연결 관리, 권한 범위 필터링, Last-Event-ID 누락 복구 단위 테스트.
 */
class NotificationSseServiceTest {

    private NotificationRepository repository;
    private ControlClock clock;
    private NotificationSseService service;

    @BeforeEach
    void setUp() {
        repository = mock(NotificationRepository.class);
        clock = new ControlClock();
        service = new NotificationSseService(
                repository, clock, Duration.ofMinutes(30), Duration.ZERO, RecordingSseEmitter::new);
    }

    @AfterEach
    void tearDown() {
        service.shutdown();
    }

    @Test
    void parseLastEventIdAcceptsNonNegativeLongs() {
        assertThat(NotificationSseService.parseLastEventId(null)).isNull();
        assertThat(NotificationSseService.parseLastEventId("   ")).isNull();
        assertThat(NotificationSseService.parseLastEventId("abc")).isNull();
        assertThat(NotificationSseService.parseLastEventId("0")).isEqualTo(0L);
        assertThat(NotificationSseService.parseLastEventId("-5")).isNull();
        assertThat(NotificationSseService.parseLastEventId(" 42 ")).isEqualTo(42L);
    }

    @Test
    void subscribeWithZeroReplaysFirstNotificationAfterEmptySnapshot() {
        FacilityAccess.Scope scope = new FacilityAccess.Scope(10L, 3L);
        when(repository.countUnreadInScope(10L, 3L)).thenReturn(1L);
        when(repository.findNotificationsAfter(10L, 3L, 0L, NotificationSseService.MAX_REPLAY_LIMIT + 1))
                .thenReturn(List.of(item(1L, "INFO", "첫 알림")));

        RecordingSseEmitter emitter = (RecordingSseEmitter) service.subscribe(scope, "0");

        assertThat(emitter.asText()).contains("event:connected", "unreadCount=0", "id:1");
    }

    @Test
    void subscribeReplaysMissedEventsInOrderAndDeduplicatesLiveDelivery() {
        FacilityAccess.Scope scope = new FacilityAccess.Scope(10L, 3L);
        NotificationListResponse.Item missed1 = item(11L, "WARNING", "누락 알림 1");
        NotificationListResponse.Item missed2 = item(12L, "CRITICAL", "누락 알림 2");
        NotificationListResponse.Item live = item(13L, "INFO", "신규 알림 3");

        when(repository.countUnreadInScope(10L, 3L)).thenReturn(3L);
        when(repository.findNotificationsAfter(10L, 3L, 10L, NotificationSseService.MAX_REPLAY_LIMIT + 1))
                .thenReturn(List.of(missed1, missed2));

        RecordingSseEmitter emitter = (RecordingSseEmitter) service.subscribe(scope, "10");

        // 이미 재전송된 ID(12)는 무시하고 신규 ID(13)만 전송해야 한다.
        service.onNotificationCreated(new NotificationCreatedEvent(3L, missed2));
        service.onNotificationCreated(new NotificationCreatedEvent(3L, live));

        String output = emitter.asText();
        assertThat(output).contains("event:connected").contains("unreadCount=1");
        assertThat(output).contains("id:11");
        assertThat(output).contains("id:12");
        assertThat(output).contains("id:13");
        assertThat(output.indexOf("id:11")).isLessThan(output.indexOf("id:12"));
        assertThat(output.indexOf("id:12")).isLessThan(output.indexOf("id:13"));
        assertThat(countOccurrences(output, "id:12")).isEqualTo(1);
        verify(repository).findNotificationsAfter(10L, 3L, 10L, NotificationSseService.MAX_REPLAY_LIMIT + 1);
    }

    @Test
    void subscribeSendsResyncWhenMissedEventsExceedLimit() {
        FacilityAccess.Scope scope = new FacilityAccess.Scope(10L, null);
        List<NotificationListResponse.Item> tooMany = IntStream.rangeClosed(1,
                NotificationSseService.MAX_REPLAY_LIMIT + 1)
                .mapToObj(i -> item(100L + i, "INFO", "알림 " + i))
                .toList();

        when(repository.countUnreadInScope(10L, null)).thenReturn(60L);
        when(repository.findNotificationsAfter(10L, null, 100L, NotificationSseService.MAX_REPLAY_LIMIT + 1))
                .thenReturn(tooMany);

        RecordingSseEmitter emitter = (RecordingSseEmitter) service.subscribe(scope, "100");

        String output = emitter.asText();
        assertThat(output).contains("event:connected");
        assertThat(output).contains("event:resync");
        assertThat(output).doesNotContain("event:notification");
    }

    @Test
    void liveDeliveryIsolatesFacilityScopeBetweenHubAndControlAdmins() {
        when(repository.countUnreadInScope(1L, null)).thenReturn(0L);
        when(repository.countUnreadInScope(2L, 3L)).thenReturn(0L);
        when(repository.countUnreadInScope(3L, 4L)).thenReturn(0L);

        RecordingSseEmitter control = (RecordingSseEmitter) service.subscribe(new FacilityAccess.Scope(1L, null), null);
        RecordingSseEmitter hub3 = (RecordingSseEmitter) service.subscribe(new FacilityAccess.Scope(2L, 3L), null);
        RecordingSseEmitter hub4 = (RecordingSseEmitter) service.subscribe(new FacilityAccess.Scope(3L, 4L), null);

        // 거점 3 알림: 통합관리자와 거점 3 관리자만 수신해야 한다.
        service.onNotificationCreated(new NotificationCreatedEvent(3L, item(21L, "WARNING", "거점3 알림")));
        // 전역(null) 알림: 통합관리자만 수신해야 한다.
        service.onNotificationCreated(new NotificationCreatedEvent(null, item(22L, "INFO", "전역 알림")));
        service.onNotificationCreated(new NotificationCreatedEvent(3L, item(23L, "WARNING", "시설 담당자 알림"),
                NotificationAudience.FACILITY));
        service.onNotificationCreated(new NotificationCreatedEvent(3L, item(24L, "WARNING", "통합관리자 알림"),
                NotificationAudience.CONTROL));

        assertThat(control.asText()).contains("id:21", "id:22", "id:24").doesNotContain("id:23");
        assertThat(hub3.asText()).contains("id:21", "id:23").doesNotContain("id:22", "id:24");
        assertThat(hub4.asText()).doesNotContain("id:21", "id:22", "id:23", "id:24");
    }

    @Test
    void excessConnectionsPerUserAreEvicted() {
        FacilityAccess.Scope scope = new FacilityAccess.Scope(7L, 3L);
        when(repository.countUnreadInScope(7L, 3L)).thenReturn(0L);

        for (int i = 0; i < NotificationSseService.MAX_CONNECTIONS_PER_USER + 3; i++) {
            service.subscribe(scope, null);
        }

        assertThat(service.activeConnectionCount()).isEqualTo(NotificationSseService.MAX_CONNECTIONS_PER_USER);
    }

    @Test
    void deadEmitterIsRemovedOnHeartbeatFailure() {
        FacilityAccess.Scope scope = new FacilityAccess.Scope(8L, null);
        when(repository.countUnreadInScope(8L, null)).thenReturn(0L);

        RecordingSseEmitter emitter = (RecordingSseEmitter) service.subscribe(scope, null);
        emitter.failNextSend = true;

        service.sendHeartbeats();

        assertThat(service.activeConnectionCount()).isZero();
    }

    private NotificationListResponse.Item item(long id, String severity, String title) {
        OffsetDateTime now = clock.now();
        return new NotificationListResponse.Item(
                id, "VIOLATION", severity, title, title + " 상세", "VIOLATION", id * 10, false, now);
    }

    private int countOccurrences(String text, String token) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(token, index)) != -1) {
            count += 1;
            index += token.length();
        }
        return count;
    }

    private static final class RecordingSseEmitter extends SseEmitter {

        private final List<String> frames = new ArrayList<>();
        private boolean failNextSend;

        private RecordingSseEmitter(long timeout) {
            super(timeout);
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (failNextSend) {
                throw new IOException("client disconnected");
            }
            StringBuilder sb = new StringBuilder();
            for (DataWithMediaType part : builder.build()) {
                sb.append(part.getData());
            }
            frames.add(sb.toString());
        }

        private String asText() {
            return String.join("", frames);
        }
    }
}
