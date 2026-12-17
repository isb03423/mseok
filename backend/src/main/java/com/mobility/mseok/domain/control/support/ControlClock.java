package com.mobility.mseok.domain.control.support;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.springframework.stereotype.Component;

/**
 * 관제·통계 도메인 공통 KST 시계(COM-10, BE-18).
 */
@Component
public class ControlClock {

    public static final ZoneId KST_ZONE = ZoneId.of("Asia/Seoul");
    public static final ZoneOffset KST_OFFSET = ZoneOffset.of("+09:00");

    private final Clock clock;

    public ControlClock() {
        this.clock = Clock.system(KST_ZONE);
    }

    public OffsetDateTime now() {
        return OffsetDateTime.now(clock).withOffsetSameInstant(KST_OFFSET);
    }

    public LocalDate today() {
        return now().toLocalDate();
    }

    public OffsetDateTime startOfDay(LocalDate date) {
        return date.atStartOfDay(KST_ZONE).toOffsetDateTime().withOffsetSameInstant(KST_OFFSET);
    }
}
