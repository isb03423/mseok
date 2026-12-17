package com.mobility.mseok.domain.control.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.mobility.mseok.domain.control.dto.AdminVehicleGpsTracksResponse;
import com.mobility.mseok.domain.control.dto.ViolationActionCreateRequest;
import com.mobility.mseok.domain.control.repository.AdminGpsRepository;
import com.mobility.mseok.domain.control.repository.AdminVehicleRepository;
import com.mobility.mseok.domain.control.repository.ViolationRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.security.FacilityAccess;

class ControlServiceUnitTest {

    @Test
    void violationTransitionsRejectDoneAndMissingReviewResult() {
        ViolationRepository repository = mock(ViolationRepository.class);
        ViolationService service = new ViolationService(repository, new ControlClock());
        FacilityAccess.Scope adminScope = new FacilityAccess.Scope(1L, null);

        assertThat(ViolationService.isTransitionAllowed("PENDING", "IN_PROGRESS")).isTrue();
        assertThat(ViolationService.isTransitionAllowed("PENDING", "DONE")).isTrue();
        assertThat(ViolationService.isTransitionAllowed("IN_PROGRESS", "DONE")).isTrue();
        assertThat(ViolationService.isTransitionAllowed("DONE", "IN_PROGRESS")).isFalse();
        assertThat(ViolationService.isTransitionAllowed("DONE", "DONE")).isFalse();

        assertThatThrownBy(() -> service.registerAction(
                adminScope, 10L, new ViolationActionCreateRequest("DONE", null, "OTHER", "메모")))
                .isInstanceOf(BusinessException.class);

        when(repository.lockViolationForUpdate(10L)).thenReturn(
                Optional.of(new ViolationRepository.LockedViolation(10L, 1L, "UNFULFILLED", "DONE")));

        assertThatThrownBy(() -> service.registerAction(
                adminScope, 10L, new ViolationActionCreateRequest("IN_PROGRESS", null, "OTHER", "재처리")))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode().getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void gpsDistanceCalculationAndHoursValidation() {
        OffsetDateTime t1 = OffsetDateTime.parse("2026-12-11T09:00:00+09:00");
        OffsetDateTime t2 = OffsetDateTime.parse("2026-12-11T09:10:00+09:00");
        double km = AdminGpsService.calculateTotalDistanceKm(List.of(
                new AdminVehicleGpsTracksResponse.Coordinate(
                        new BigDecimal("36.601300"), new BigDecimal("126.660800"), t1, new BigDecimal("50.00")),
                new AdminVehicleGpsTracksResponse.Coordinate(
                        new BigDecimal("36.691300"), new BigDecimal("126.660800"), t2, new BigDecimal("55.00"))));
        assertThat(km).isBetween(9.5, 10.5);

        AdminGpsService gpsService = new AdminGpsService(
                mock(AdminGpsRepository.class), mock(AdminVehicleRepository.class), new ControlClock());
        assertThatThrownBy(() -> gpsService.getRealtimeVehicleDetail(1L, 0))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> gpsService.getRealtimeVehicleDetail(1L, 100))
                .isInstanceOf(BusinessException.class);
    }
}
