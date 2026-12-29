package com.mobility.mseok.domain.control.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminCertificateDetailResponse;
import com.mobility.mseok.domain.control.repository.AdminCertificateRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;

import lombok.RequiredArgsConstructor;

/**
 * 관할 소독필증 상세 조회 서비스(ADM-12).
 */
@Service
@RequiredArgsConstructor
public class AdminCertificateService {

    private final AdminCertificateRepository certificateRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true)
    public AdminCertificateDetailResponse getCertificateDetail(long certificateId) {
        AdminCertificateRepository.CertificateDetailRow detail = certificateRepository
                .findCertificateDetail(certificateId, clock.now())
                .orElseThrow(() -> ControlSupport.notFound("소독필증을 찾을 수 없습니다."));

        return new AdminCertificateDetailResponse(
                detail.certificateId(),
                detail.certificateNo(),
                detail.plateNumber(),
                detail.vehicleType(),
                ControlSupport.maskName(detail.driverName()),
                ControlSupport.maskPhone(detail.driverPhone()),
                detail.facilityName(),
                detail.region(),
                detail.disinfectionZoneType(),
                detail.regionName(),
                detail.facilityAddress(),
                detail.disinfectedAt(),
                detail.validUntil(),
                detail.disinfectionNote(),
                detail.routeFrom(),
                detail.routeTo(),
                detail.status());
    }

    @Transactional(readOnly = true)
    public DriverPersonalInformation getDriverPersonalInformation(long certificateId) {
        AdminCertificateRepository.CertificateDetailRow detail = certificateRepository
                .findCertificateDetail(certificateId, clock.now())
                .orElseThrow(() -> ControlSupport.notFound("소독필증을 찾을 수 없습니다."));
        return new DriverPersonalInformation(detail.driverName(), detail.driverPhone());
    }

    public record DriverPersonalInformation(String driverName, String driverPhone) {
    }
}
