package com.mobility.mseok.domain.control.dto;

import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 거점 담당 시설 차량 출입 이력 및 KPI 응답(HUB-11).
 */
public record HubVisitListResponse(
        Summary summary,
        List<AdminVisitListResponse.Item> items,
        PageInfo pageInfo) {

    public record Summary(
            long todayCount,
            long todayDiff,
            long confirmedCount,
            long unconfirmedCount,
            long cumulativeCount) {
    }
}
