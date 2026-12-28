package com.mobility.mseok.domain.auth.dto;

import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

public record LivestockManagerListResponse(List<LivestockManagerResponse> items, PageInfo pageInfo) {
}
