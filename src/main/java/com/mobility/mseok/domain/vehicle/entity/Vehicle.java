package com.mobility.mseok.domain.vehicle.entity;

import java.time.OffsetDateTime;

import com.mobility.mseok.domain.vehicle.enums.VehicleStatus;
import com.mobility.mseok.domain.vehicle.enums.VehicleType;
import com.mobility.mseok.global.entity.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 현재 등록 차량(DB 테이블 정의서 v3의 vehicle + API-01/02용 owner_user_id).
 */
@Getter
@Entity
@Table(name = "vehicle")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vehicle extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "vehicle_id")
    private Long vehicleId;

    @Column(name = "owner_user_id", nullable = false)
    private Long ownerUserId;

    @Column(name = "plate_no", nullable = false, length = 20, unique = true)
    private String plateNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "vehicle_type", nullable = false, length = 10)
    private VehicleType vehicleType;

    @Column(name = "registration_no", length = 30, unique = true)
    private String registrationNo;

    @Column(name = "home_facility_id")
    private Long homeFacilityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private VehicleStatus status;

    @Column(name = "registered_at", nullable = false)
    private OffsetDateTime registeredAt;

    @Column(name = "memo", length = 255)
    private String memo;

    @Builder
    private Vehicle(Long ownerUserId, String plateNo, VehicleType vehicleType, Long homeFacilityId, String memo,
            OffsetDateTime registeredAt) {
        this.ownerUserId = ownerUserId;
        this.plateNo = plateNo;
        this.vehicleType = vehicleType;
        this.homeFacilityId = homeFacilityId;
        this.status = VehicleStatus.ACTIVE;
        this.registeredAt = registeredAt;
        this.memo = memo;
    }
}
