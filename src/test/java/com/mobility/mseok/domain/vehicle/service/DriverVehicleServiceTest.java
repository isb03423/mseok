package com.mobility.mseok.domain.vehicle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import com.mobility.mseok.domain.vehicle.dto.MyVehiclesResponse;
import com.mobility.mseok.domain.vehicle.dto.VehicleRegisterRequest;
import com.mobility.mseok.domain.vehicle.dto.VehicleResponse;
import com.mobility.mseok.domain.vehicle.entity.Vehicle;
import com.mobility.mseok.domain.vehicle.enums.VehicleStatus;
import com.mobility.mseok.domain.vehicle.enums.VehicleType;
import com.mobility.mseok.domain.vehicle.mapper.VehicleMapper;
import com.mobility.mseok.domain.vehicle.repository.VehicleRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

@ExtendWith(MockitoExtension.class)
class DriverVehicleServiceTest {

    private static final OffsetDateTime FIXED_NOW = OffsetDateTime.of(2026, 12, 11, 12, 0, 0, 0, ZoneOffset.ofHours(9));

    @Mock
    private VehicleRepository vehicleRepository;

    private DriverVehicleService service;

    @BeforeEach
    void setUp() {
        VehicleMapper mapper = Mappers.getMapper(VehicleMapper.class);
        Clock fixedClock = Clock.fixed(Instant.from(FIXED_NOW), ZoneId.of("Asia/Seoul"));
        service = new DriverVehicleService(vehicleRepository, mapper, fixedClock, null);
    }

    @Test
    void getMyVehiclesWithoutFilterReturnsOwnVehiclesOnly() {
        Vehicle ownVehicle = Vehicle.builder()
                .ownerUserId(10L)
                .plateNo("12가3456")
                .vehicleType(VehicleType.VT01)
                .registeredAt(FIXED_NOW)
                .build();
        when(vehicleRepository.findAllByOwnerUserIdOrderByVehicleIdDesc(10L)).thenReturn(List.of(ownVehicle));

        MyVehiclesResponse response = service.getMyVehicles(10L, null);

        assertThat(response.registered()).isTrue();
        assertThat(response.vehicles()).hasSize(1);
        assertThat(response.vehicles().get(0).plateNumber()).isEqualTo("12가3456");
    }

    @Test
    void getMyVehiclesWithPlateNumberExcludesOtherDriversVehicle() {
        when(vehicleRepository.findByOwnerUserIdAndPlateNo(10L, "12가3456")).thenReturn(Optional.empty());

        MyVehiclesResponse response = service.getMyVehicles(10L, "12 가 3456");

        assertThat(response.registered()).isFalse();
        assertThat(response.vehicles()).isEmpty();
        verify(vehicleRepository).findByOwnerUserIdAndPlateNo(10L, "12가3456");
    }

    @Test
    void getMyVehiclesWithInvalidPlateNumberThrowsBadRequest() {
        assertThatThrownBy(() -> service.getMyVehicles(10L, "INVALID")).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_PLATE_NUMBER);
    }

    @Test
    void registerMyVehicleNormalizesPlateAndSavesAsActive() {
        when(vehicleRepository.existsByPlateNo("경기80아1234")).thenReturn(false);
        when(vehicleRepository.saveAndFlush(any(Vehicle.class))).thenAnswer(invocation -> invocation.getArgument(0));

        VehicleRegisterRequest request = new VehicleRegisterRequest("경기 80 아 1234", VehicleType.VT05, null,
                "  사료 운반 차량  ");
        VehicleResponse response = service.registerMyVehicle(10L, request);

        ArgumentCaptor<Vehicle> captor = ArgumentCaptor.forClass(Vehicle.class);
        verify(vehicleRepository).saveAndFlush(captor.capture());
        Vehicle saved = captor.getValue();

        assertThat(saved.getOwnerUserId()).isEqualTo(10L);
        assertThat(saved.getPlateNo()).isEqualTo("경기80아1234");
        assertThat(saved.getStatus()).isEqualTo(VehicleStatus.ACTIVE);
        assertThat(saved.getRegisteredAt()).isEqualTo(FIXED_NOW);
        assertThat(saved.getMemo()).isEqualTo("사료 운반 차량");
        assertThat(response.plateNumber()).isEqualTo("경기80아1234");
        assertThat(response.vehicleType()).isEqualTo(VehicleType.VT05);
    }

    @Test
    void registerMyVehicleRejectsDuplicatePlate() {
        when(vehicleRepository.existsByPlateNo("12가3456")).thenReturn(true);

        VehicleRegisterRequest request = new VehicleRegisterRequest("12 가 3456", VehicleType.VT01, null, null);

        assertThatThrownBy(() -> service.registerMyVehicle(10L, request)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VEHICLE_ALREADY_EXISTS);
    }

    @Test
    void registerMyVehicleTranslatesConcurrentUniqueViolationToConflict() {
        when(vehicleRepository.existsByPlateNo("12가3456")).thenReturn(false);
        when(vehicleRepository.saveAndFlush(any(Vehicle.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key violates uk_vehicle_plate_no"));

        VehicleRegisterRequest request = new VehicleRegisterRequest("12가3456", VehicleType.VT01, null, null);

        assertThatThrownBy(() -> service.registerMyVehicle(10L, request)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.VEHICLE_ALREADY_EXISTS);
    }

    @Test
    void registerMyVehicleRethrowsUnrelatedIntegrityViolation() {
        when(vehicleRepository.existsByPlateNo("12가3456")).thenReturn(false);
        when(vehicleRepository.saveAndFlush(any(Vehicle.class)))
                .thenThrow(new DataIntegrityViolationException("some other db error"));

        VehicleRegisterRequest request = new VehicleRegisterRequest("12가3456", VehicleType.VT01, null, null);

        assertThatThrownBy(() -> service.registerMyVehicle(10L, request))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
