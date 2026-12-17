package com.mobility.mseok.domain.facility.entity;

import java.math.BigDecimal;

import com.mobility.mseok.domain.facility.enums.FacilitySubtype;
import com.mobility.mseok.domain.facility.enums.FacilityType;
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
 * 방역 시설 기준 정보(DB 테이블 정의서 v3의 facility).
 */
@Getter
@Entity
@Table(name = "facility")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Facility extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "facility_id")
    private Long facilityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "facility_type", nullable = false, length = 30)
    private FacilityType facilityType;

    @Enumerated(EnumType.STRING)
    @Column(name = "facility_subtype", length = 30)
    private FacilitySubtype facilitySubtype;

    @Column(name = "is_high_risk", nullable = false)
    private boolean highRisk;

    @Column(name = "facility_name", nullable = false, length = 100)
    private String facilityName;

    @Column(name = "address", length = 255)
    private String address;

    @Column(name = "latitude", precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(name = "region", length = 50)
    private String region;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Builder
    private Facility(FacilityType facilityType, FacilitySubtype facilitySubtype, boolean highRisk, String facilityName,
            String address, BigDecimal latitude, BigDecimal longitude, String region, Boolean active) {
        this.facilityType = facilityType;
        this.facilitySubtype = facilitySubtype;
        this.highRisk = highRisk;
        this.facilityName = facilityName;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
        this.region = region;
        this.active = active == null || active;
    }
}
