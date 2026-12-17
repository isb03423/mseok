package com.mobility.mseok.domain.control.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class ControlSupportTest {

    @Test
    void convertsUtcTimestampToKstOffset() {
        OffsetDateTime utc = OffsetDateTime.of(2026, 12, 11, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime kst = ControlSupport.toKst(utc);

        assertThat(kst.getOffset()).isEqualTo(ControlClock.KST_OFFSET);
        assertThat(kst.getHour()).isEqualTo(9);
    }

    @Test
    void validatesDateRangeAndRejectsReversedRange() {
        ControlSupport.TimeRange range = ControlSupport.parseDateRange(
                LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11));
        assertThat(range.start()).isEqualTo(OffsetDateTime.parse("2026-12-10T00:00:00+09:00"));
        assertThat(range.end()).isEqualTo(OffsetDateTime.parse("2026-12-12T00:00:00+09:00"));
        assertThat(range.endExclusive()).isTrue();

        assertThatThrownBy(() -> ControlSupport.parseDateRange(
                LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 11)))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT);
    }

    @Test
    void enforcesSortWhitelistAndMasksPii() {
        Map<String, String> whitelist = Map.of("enteredAt,desc", "ve.attempted_at DESC, ve.entry_id DESC");
        assertThat(ControlSupport.resolveSort(null, whitelist, "default")).isEqualTo("default");
        assertThat(ControlSupport.resolveSort("enteredAt,desc", whitelist, "default"))
                .isEqualTo("ve.attempted_at DESC, ve.entry_id DESC");
        assertThatThrownBy(() -> ControlSupport.resolveSort("plate_no; DROP TABLE vehicle", whitelist, "default"))
                .isInstanceOf(BusinessException.class);

        assertThat(ControlSupport.maskPhone("010-1234-5678")).isEqualTo("010-****-5678");
        assertThat(ControlSupport.maskName("홍길동")).isEqualTo("홍*동");
        assertThat(ControlSupport.maskName("김철")).isEqualTo("김*");
        assertThat(ControlSupport.maskName(null)).isNull();
    }

    @Test
    void buildsProblemExceptionsWithStableCodes() {
        BusinessException notFound = ControlSupport.notFound("없음");
        assertThat(notFound.getErrorCode().getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notFound.getErrorCode().name()).isEqualTo("RESOURCE_NOT_FOUND");

        BusinessException conflict = ControlSupport.conflict("충돌");
        assertThat(conflict.getErrorCode().getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getErrorCode().name()).isEqualTo("STATE_CONFLICT");

        assertThatThrownBy(() -> ControlSupport.validateRequiredEnum("INVALID", Set.of("A", "B"), "field"))
                .isInstanceOf(BusinessException.class);
    }
}
