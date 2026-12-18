package com.mobility.mseok.domain.control.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.AdminCertificateDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminCertificateListResponse;
import com.mobility.mseok.domain.control.repository.AdminCertificateRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.global.response.PageInfo;

import lombok.RequiredArgsConstructor;

/**
 * 관할 소독필증 목록 및 상세 조회 서비스(ADM-11, ADM-12).
 */
@Service
@RequiredArgsConstructor
public class AdminCertificateService {

    private static final Set<String> CERTIFICATE_STATUSES = Set.of("ALL", "VALID", "EXPIRED");

    private final AdminCertificateRepository certificateRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true)
    public AdminCertificateListResponse getCertificates(LocalDate fromDate, LocalDate toDate, Long facilityId,
            List<String> regions, String keyword, String status, int page, int size) {
        long offset = PageInfo.offset(page, size);
        ControlSupport.TimeRange timeRange = ControlSupport.parseDateRange(fromDate, toDate);
        String trimmedKeyword = ControlSupport.trimToNull(keyword);
        List<String> regionNames = regions == null
                ? List.of()
                : regions.stream().map(String::trim).filter(name -> !name.isEmpty()).distinct().toList();
        String validatedStatus = ControlSupport.validateOptionalEnum(status, CERTIFICATE_STATUSES, "status");
        if (validatedStatus == null) {
            validatedStatus = "ALL";
        }

        OffsetDateTime now = clock.now();
        LocalDate today = now.toLocalDate();
        AdminCertificateRepository.CertificateSummaryCounts counts = certificateRepository.findSummaryCounts(
                facilityId, regionNames, now, clock.startOfDay(today), clock.startOfDay(today.plusDays(1)));
        AdminCertificateListResponse.Summary summary = new AdminCertificateListResponse.Summary(
                counts.todayIssuedCount(),
                counts.validCount(),
                ControlSupport.calculateRate(counts.validCount(), counts.totalCount()),
                counts.expiredCount());

        long total = certificateRepository.countCertificates(
                timeRange, facilityId, regionNames, trimmedKeyword, validatedStatus, now);
        List<AdminCertificateListResponse.Item> items = total == 0
                ? List.of()
                : certificateRepository.findCertificates(
                        timeRange, facilityId, regionNames, trimmedKeyword, validatedStatus, now, offset, size);
        return new AdminCertificateListResponse(summary, items, PageInfo.of(page, size, total));
    }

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
                detail.disinfectedAt(),
                detail.validUntil(),
                detail.disinfectionNote(),
                detail.routeFrom(),
                detail.routeTo(),
                detail.status());
    }
}
