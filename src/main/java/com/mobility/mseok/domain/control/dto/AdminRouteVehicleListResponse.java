package com.mobility.mseok.domain.control.dto;

import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

public record AdminRouteVehicleListResponse(List<Item> items, PageInfo pageInfo) {

    public record Item(long vehicleId, String plateNumber, String vehicleType, String status, String region) {
    }
}
