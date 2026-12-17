package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 관할 소독필증 목록 및 KPI 요약 응답(ADM-11).
 */
public record AdminCertificateListResponse(
        Summary summary,
        List<Item> items,
        PageInfo pageInfo) {

    public record Summary(
            long todayIssuedCount,
            long validCount,
            double validRate,
            long expiredCount) {
    }

    public record Item(
            long certificateId,
            OffsetDateTime issuedAt,
            String plateNumber,
            String certificateNo,
            String facilityName,
            String status) {
    }
}
