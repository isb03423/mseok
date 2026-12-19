package com.mobility.mseok.domain.control.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.domain.control.support.NotificationAudience;

import lombok.RequiredArgsConstructor;

/**
 * 관제·거점 알림 조회 및 사용자별 읽음 처리 저장소(COM-04, COM-05).
 */
@Repository
@RequiredArgsConstructor
public class NotificationRepository {

    private static final RowMapper<NotificationListResponse.Item> ITEM_ROW_MAPPER = (rs,
            rowNum) -> new NotificationListResponse.Item(
                    rs.getLong("notification_id"),
                    rs.getString("category"),
                    rs.getString("severity"),
                    rs.getString("title"),
                    rs.getString("message"),
                    rs.getString("target_type"),
                    ControlSupport.getNullableLong(rs, "target_id"),
                    rs.getBoolean("is_read"),
                    ControlSupport.toKst(rs, "created_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public long findLatestNotificationId(Long facilityId) {
        String sql = "SELECT COALESCE(MAX(notification_id), 0) FROM notification n WHERE 1 = 1";
        MapSqlParameterSource params = new MapSqlParameterSource();
        sql += audienceFilter(params, facilityId);
        Long latestId = jdbc.queryForObject(sql, params, Long.class);
        return latestId == null ? 0L : latestId;
    }

    public long countUnreadInScope(long userId, Long facilityId) {
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*)
                FROM notification n
                LEFT JOIN notification_read nr
                       ON nr.notification_id = n.notification_id
                      AND nr.user_id = :userId
                WHERE nr.notification_id IS NULL
                """);
        sql.append(audienceFilter(params, facilityId));
        Long count = jdbc.queryForObject(sql.toString(), params, Long.class);
        return count == null ? 0L : count;
    }

    public long countNotifications(long userId, Long facilityId, String category, boolean unreadOnly) {
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        String where = buildWhere(params, facilityId, category, unreadOnly);
        String sql = """
                SELECT COUNT(*)
                FROM notification n
                LEFT JOIN notification_read nr
                       ON nr.notification_id = n.notification_id
                      AND nr.user_id = :userId
                """ + where;
        Long count = jdbc.queryForObject(sql, params, Long.class);
        return count == null ? 0L : count;
    }

    public List<NotificationListResponse.Item> findNotifications(long userId, Long facilityId, String category,
            boolean unreadOnly, long offset, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        String where = buildWhere(params, facilityId, category, unreadOnly);
        params.addValue("limit", size);
        params.addValue("offset", offset);

        String sql = """
                SELECT n.notification_id,
                       n.category,
                       n.severity,
                       n.title,
                       n.message,
                       n.target_type,
                       n.target_id,
                       (nr.notification_id IS NOT NULL) AS is_read,
                       n.created_at
                FROM notification n
                LEFT JOIN notification_read nr
                       ON nr.notification_id = n.notification_id
                      AND nr.user_id = :userId
                """ + where + """
                 ORDER BY n.created_at DESC, n.notification_id DESC
                LIMIT :limit OFFSET :offset
                """;
        return jdbc.query(sql, params, ITEM_ROW_MAPPER);
    }

    /**
     * SSE 재연결 시 Last-Event-ID 이후에 생성된 권한 범위 내 알림을 생성 순서대로 조회한다.
     */
    public List<NotificationListResponse.Item> findNotificationsAfter(long userId, Long facilityId, long lastEventId,
            int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("lastEventId", lastEventId)
                .addValue("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT n.notification_id,
                       n.category,
                       n.severity,
                       n.title,
                       n.message,
                       n.target_type,
                       n.target_id,
                       (nr.notification_id IS NOT NULL) AS is_read,
                       n.created_at
                FROM notification n
                LEFT JOIN notification_read nr
                       ON nr.notification_id = n.notification_id
                      AND nr.user_id = :userId
                WHERE n.notification_id > :lastEventId
                """);
        sql.append(audienceFilter(params, facilityId));
        sql.append(" ORDER BY n.notification_id ASC LIMIT :limit");
        return jdbc.query(sql.toString(), params, ITEM_ROW_MAPPER);
    }

    public Optional<NotificationTarget> findNotificationTarget(long notificationId) {
        String sql = """
                SELECT notification_id, facility_id, audience FROM notification
                WHERE notification_id = :notificationId
                """;
        List<NotificationTarget> rows = jdbc.query(
                sql,
                new MapSqlParameterSource("notificationId", notificationId),
                (rs, rowNum) -> new NotificationTarget(
                        rs.getLong("notification_id"),
                        ControlSupport.getNullableLong(rs, "facility_id"),
                        NotificationAudience.valueOf(rs.getString("audience"))));
        return rows.stream().findFirst();
    }

    public void markAsReadIdempotent(long notificationId, long userId, OffsetDateTime readAt) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("notificationId", notificationId)
                .addValue("userId", userId)
                .addValue("readAt", readAt, Types.TIMESTAMP_WITH_TIMEZONE);
        String sql = """
                INSERT INTO notification_read (notification_id, user_id, read_at)
                VALUES (:notificationId, :userId, :readAt)
                ON CONFLICT (notification_id, user_id) DO NOTHING
                """;
        jdbc.update(sql, params);
    }

    public void markAllAsReadInScope(long userId, Long facilityId, OffsetDateTime readAt) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("readAt", readAt, Types.TIMESTAMP_WITH_TIMEZONE);
        StringBuilder sql = new StringBuilder("""
                INSERT INTO notification_read (notification_id, user_id, read_at)
                SELECT n.notification_id, :userId, :readAt
                FROM notification n
                LEFT JOIN notification_read nr
                       ON nr.notification_id = n.notification_id
                      AND nr.user_id = :userId
                WHERE nr.notification_id IS NULL
                """);
        sql.append(audienceFilter(params, facilityId));
        sql.append(" ON CONFLICT (notification_id, user_id) DO NOTHING");
        jdbc.update(sql.toString(), params);
    }

    private String buildWhere(MapSqlParameterSource params, Long facilityId, String category, boolean unreadOnly) {
        StringBuilder where = new StringBuilder("WHERE 1 = 1");
        where.append(audienceFilter(params, facilityId));
        if (category != null && !"ALL".equals(category)) {
            where.append(" AND n.category = :category");
            params.addValue("category", category);
        }
        if (unreadOnly) {
            where.append(" AND nr.notification_id IS NULL");
        }
        return where.toString();
    }

    private String audienceFilter(MapSqlParameterSource params, Long facilityId) {
        if (facilityId == null) {
            return " AND n.audience IN ('ALL', 'CONTROL')";
        }
        params.addValue("facilityId", facilityId);
        return " AND n.facility_id = :facilityId AND n.audience IN ('ALL', 'FACILITY')";
    }

    public record NotificationTarget(long notificationId, Long facilityId, NotificationAudience audience) {
        public NotificationTarget(long notificationId, Long facilityId) {
            this(notificationId, facilityId, NotificationAudience.ALL);
        }
    }
}
