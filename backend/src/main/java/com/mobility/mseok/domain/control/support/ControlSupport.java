package com.mobility.mseok.domain.control.support;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mobility.mseok.domain.auth.service.AuthCryptoSupport;
import com.mobility.mseok.domain.vehicle.PlateNumberNormalizer;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

/**
 * 관제 API 공통 유틸리티: KST 변환, 날짜 범위 검증, 정렬 화이트리스트, 개인정보 마스킹, 오류 생성.
 */
public final class ControlSupport {

    private ControlSupport() {
    }

    public static BusinessException notFound(String detail) {
        return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, detail);
    }

    public static BusinessException conflict(String detail) {
        return new BusinessException(ErrorCode.STATE_CONFLICT, detail);
    }

    public static BusinessException invalidInput(String detail) {
        return new BusinessException(ErrorCode.INVALID_INPUT, detail);
    }

    public static OffsetDateTime toKst(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.withOffsetSameInstant(ControlClock.KST_OFFSET);
    }

    public static OffsetDateTime toKst(OffsetDateTime value) {
        return value == null ? null : value.withOffsetSameInstant(ControlClock.KST_OFFSET);
    }

    public static Long getNullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    public static BigDecimal getNullableBigDecimal(ResultSet rs, String column) throws SQLException {
        return rs.getBigDecimal(column);
    }

    public static String normalizeSearchPlate(String rawPlate) {
        if (rawPlate == null || rawPlate.isBlank()) {
            return null;
        }
        String normalized = PlateNumberNormalizer.normalize(rawPlate);
        return normalized.isEmpty() ? null : normalized;
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String validateOptionalEnum(String value, Set<String> allowed, String fieldName) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase();
        if (!allowed.contains(upper)) {
            throw invalidInput(fieldName + " 값이 올바르지 않습니다.");
        }
        return upper;
    }

    public static String validateRequiredEnum(String value, Set<String> allowed, String fieldName) {
        String resolved = validateOptionalEnum(value, allowed, fieldName);
        if (resolved == null) {
            throw invalidInput(fieldName + " 값은 필수입니다.");
        }
        return resolved;
    }

    public static String resolveSort(String sort, Map<String, String> whitelist, String defaultClause) {
        String trimmed = trimToNull(sort);
        if (trimmed == null) {
            return defaultClause;
        }
        String clause = whitelist.get(trimmed);
        if (clause == null) {
            throw invalidInput("허용되지 않은 정렬 조건입니다.");
        }
        return clause;
    }

    public static TimeRange parseDateRange(LocalDate fromDate, LocalDate toDate) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw invalidInput("조회 시작일은 종료일보다 이후일 수 없습니다.");
        }
        OffsetDateTime start = fromDate == null
                ? null
                : fromDate.atStartOfDay(ControlClock.KST_ZONE).toOffsetDateTime()
                        .withOffsetSameInstant(ControlClock.KST_OFFSET);
        OffsetDateTime endExclusive = toDate == null
                ? null
                : toDate.plusDays(1).atStartOfDay(ControlClock.KST_ZONE)
                        .toOffsetDateTime().withOffsetSameInstant(ControlClock.KST_OFFSET);
        return new TimeRange(start, endExclusive, true);
    }

    /**
     * yyyy-MM-dd 또는 ISO 8601 OffsetDateTime 문자열을 KST 시간 범위로 해석한다.
     */
    public static TimeRange parseFlexibleTimeRange(String rawFrom, String rawTo) {
        String from = trimToNull(rawFrom);
        String to = trimToNull(rawTo);
        OffsetDateTime start = null;
        OffsetDateTime end = null;
        boolean endExclusive = false;

        if (from != null) {
            start = parseStartBound(from);
        }
        if (to != null) {
            ParsedBound parsed = parseEndBound(to);
            end = parsed.timestamp();
            endExclusive = parsed.exclusive();
        }
        if (start != null && end != null) {
            boolean invalid = endExclusive ? !start.isBefore(end) : start.isAfter(end);
            if (invalid) {
                throw invalidInput("조회 시작 시각은 종료 시각보다 이후일 수 없습니다.");
            }
        }
        return new TimeRange(start, end, endExclusive);
    }

    private static OffsetDateTime parseStartBound(String raw) {
        try {
            if (raw.length() == 10) {
                return LocalDate.parse(raw).atStartOfDay(ControlClock.KST_ZONE).toOffsetDateTime()
                        .withOffsetSameInstant(ControlClock.KST_OFFSET);
            }
            return OffsetDateTime.parse(raw).withOffsetSameInstant(ControlClock.KST_OFFSET);
        } catch (DateTimeParseException exception) {
            throw invalidInput("조회 시작 날짜 형식이 올바르지 않습니다.");
        }
    }

    private static ParsedBound parseEndBound(String raw) {
        try {
            if (raw.length() == 10) {
                OffsetDateTime nextDay = LocalDate.parse(raw).plusDays(1).atStartOfDay(ControlClock.KST_ZONE)
                        .toOffsetDateTime().withOffsetSameInstant(ControlClock.KST_OFFSET);
                return new ParsedBound(nextDay, true);
            }
            return new ParsedBound(OffsetDateTime.parse(raw).withOffsetSameInstant(ControlClock.KST_OFFSET), false);
        } catch (DateTimeParseException exception) {
            throw invalidInput("조회 종료 날짜 형식이 올바르지 않습니다.");
        }
    }

    public static double calculateRate(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return BigDecimal.valueOf(numerator * 100.0 / denominator)
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    public static double round1(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    public static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    public static String maskPhone(String rawPhone) {
        String trimmed = trimToNull(rawPhone);
        if (trimmed == null) {
            return null;
        }
        String digits = trimmed.replaceAll("[\\s-]", "");
        return AuthCryptoSupport.maskPhone(digits);
    }

    public static String maskName(String rawName) {
        String trimmed = trimToNull(rawName);
        if (trimmed == null) {
            return null;
        }
        int length = trimmed.length();
        if (length == 1) {
            return "*";
        }
        if (length == 2) {
            return trimmed.charAt(0) + "*";
        }
        return trimmed.charAt(0) + "*".repeat(length - 2) + trimmed.charAt(length - 1);
    }

    // 기존 단일 지역명과 시·도 정식 명칭 및 약칭을 함께 받는다.
    public static List<String> regionPatterns(String raw) {
        List<String> patterns = Arrays.stream(raw.split(","))
                .map(String::trim).filter(value -> !value.isEmpty())
                .map(value -> "%" + escapeLike(value) + "%").distinct().toList();
        return patterns.isEmpty() ? List.of("%" + escapeLike(raw) + "%") : patterns;
    }

    public static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public record TimeRange(OffsetDateTime start, OffsetDateTime end, boolean endExclusive) {
    }

    private record ParsedBound(OffsetDateTime timestamp, boolean exclusive) {
    }
}
