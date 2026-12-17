
package com.mobility.mseok.domain.operations.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Repository
@RequiredArgsConstructor
public class OperationRepository {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private final JdbcClient jdbc;

    public Map<String, Object> one(String sql, Map<String, ?> values) {
        return jdbc.sql(sql).params(values).query(OperationRepository::row).optional()
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    public <T> T optional(String sql, Map<String, ?> values, RowMapper<T> mapper) {
        return jdbc.sql(sql).params(values).query(mapper).optional().orElse(null);
    }

    public List<Map<String, Object>> list(String sql, Map<String, ?> values) {
        return jdbc.sql(sql).params(values).query(OperationRepository::row).list();
    }

    public long count(String sql, Map<String, ?> values) {
        return jdbc.sql(sql).params(values).query(Long.class).single();
    }

    public int update(String sql, Map<String, ?> values) {
        return jdbc.sql(sql).params(values).update();
    }

    public void lockFacility(long id) {
        one("SELECT facility_id FROM facility WHERE facility_id = :id AND is_active FOR UPDATE", Map.of("id", id));
    }

    private static Map<String, Object> row(ResultSet rs, int index) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int column = 1; column <= rs.getMetaData().getColumnCount(); column++) {
            String key = rs.getMetaData().getColumnLabel(column);
            Object value = rs.getMetaData().getColumnTypeName(column).equals("timestamptz")
                    ? rs.getObject(column, OffsetDateTime.class)
                    : rs.getObject(column);
            row.put(key, value instanceof OffsetDateTime date ? date.withOffsetSameInstant(KST) : value);
        }
        return row;
    }
}
