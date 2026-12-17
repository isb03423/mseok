package com.mobility.mseok.domain.vehicle.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.vehicle.PlateNumberNormalizer;
import com.mobility.mseok.domain.vehicle.dto.MyVehiclesResponse;
import com.mobility.mseok.domain.vehicle.dto.VehicleRegisterRequest;
import com.mobility.mseok.domain.vehicle.dto.VehicleResponse;
import com.mobility.mseok.domain.vehicle.entity.Vehicle;
import com.mobility.mseok.domain.vehicle.mapper.VehicleMapper;
import com.mobility.mseok.domain.vehicle.repository.VehicleRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 운전자 본인 차량 조회·등록(API-01, API-02).
 *
 * <p>
 * shortcut: 소유 관계 외부 검증 및 등록신청서 심사 절차는 팀 정책 확정 전까지 생략하고, 로그인한 운전자를 owner_user_id로 바로 ACTIVE 등록한다.
 */
@Service
@RequiredArgsConstructor
public class DriverVehicleService {

    private static final String PLATE_NO_UNIQUE_CONSTRAINT = "uk_vehicle_plate_no";

    private final VehicleRepository vehicleRepository;
    private final VehicleMapper vehicleMapper;
    private final Clock clock;
    private final JdbcClient jdbc;

    @Transactional(readOnly = true)
    public MyVehiclesResponse getMyVehicles(Long ownerUserId, String plateNumber) {
        List<VehicleResponse> vehicles;
        if (plateNumber == null || plateNumber.isBlank()) {
            vehicles = vehicleRepository.findAllByOwnerUserIdOrderByVehicleIdDesc(ownerUserId).stream()
                    .map(vehicleMapper::toResponse)
                    .toList();
        } else {
            String normalizedPlateNo = PlateNumberNormalizer.normalizeAndValidate(plateNumber);
            vehicles = vehicleRepository.findByOwnerUserIdAndPlateNo(ownerUserId, normalizedPlateNo)
                    .map(vehicleMapper::toResponse)
                    .map(List::of)
                    .orElseGet(List::of);
        }
        return new MyVehiclesResponse(!vehicles.isEmpty(), vehicles);
    }

    @Transactional
    public VehicleResponse registerMyVehicle(Long ownerUserId, VehicleRegisterRequest request) {
        String normalizedPlateNo = PlateNumberNormalizer.normalizeAndValidate(request.plateNumber());
        if (vehicleRepository.existsByPlateNo(normalizedPlateNo)) {
            throw new BusinessException(ErrorCode.VEHICLE_ALREADY_EXISTS);
        }

        boolean suppliedRegistration = request.ownershipType() != null || request.companyName() != null
                || request.privacyConsent() != null;
        if (suppliedRegistration
                && (request.ownershipType() == null || !Boolean.TRUE.equals(request.privacyConsent()))) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "소유 구분과 개인정보 수집 동의가 필요합니다.");
        }
        if (request.homeFacilityId() != null && jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM facility WHERE facility_id = :id AND is_active)
                """).param("id", request.homeFacilityId()).query(Boolean.class).single() == Boolean.FALSE) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "사용할 수 없는 소속 시설입니다.");
        }
        String normalizedMemo = normalizeMemo(request.memo());
        Vehicle vehicle = Vehicle.builder()
                .ownerUserId(ownerUserId)
                .plateNo(normalizedPlateNo)
                .vehicleType(request.vehicleType())
                .homeFacilityId(request.homeFacilityId())
                .memo(normalizedMemo)
                .registeredAt(OffsetDateTime.now(clock))
                .build();

        try {
            // 동시 등록 경합 시 DB 고유 제약 위반을 트랜잭션 커밋 전 여기서 잡아 409로 변환한다(BE-15).
            Vehicle saved = vehicleRepository.saveAndFlush(vehicle);
            if (suppliedRegistration) {
                jdbc.sql("""
                        INSERT INTO driver_vehicle_registration
                            (vehicle_id, applicant_id, ownership_type, company_name, privacy_consent, consented_at)
                        VALUES (:vehicle, :applicant, :ownership, :company, true, :at)
                        """).param("vehicle", saved.getVehicleId()).param("applicant", ownerUserId)
                        .param("ownership", request.ownershipType().name())
                        .param("company", normalizeMemo(request.companyName()))
                        .param("at", saved.getRegisteredAt()).update();
            }
            return vehicleMapper.toResponse(saved);
        } catch (DataIntegrityViolationException exception) {
            if (isPlateNoUniqueViolation(exception)) {
                throw new BusinessException(ErrorCode.VEHICLE_ALREADY_EXISTS);
            }
            throw exception;
        }
    }

    private String normalizeMemo(String memo) {
        if (memo == null || memo.isBlank()) {
            return null;
        }
        return memo.trim();
    }

    private boolean isPlateNoUniqueViolation(DataIntegrityViolationException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException constraintViolation
                    && PLATE_NO_UNIQUE_CONSTRAINT.equalsIgnoreCase(constraintViolation.getConstraintName())) {
                return true;
            }
            if (cause.getMessage() != null && cause.getMessage().contains(PLATE_NO_UNIQUE_CONSTRAINT)) {
                return true;
            }
        }
        return false;
    }
}
