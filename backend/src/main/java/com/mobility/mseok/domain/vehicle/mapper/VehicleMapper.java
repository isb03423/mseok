package com.mobility.mseok.domain.vehicle.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import com.mobility.mseok.domain.vehicle.dto.VehicleResponse;
import com.mobility.mseok.domain.vehicle.entity.Vehicle;

/**
 * componentModel="spring"과 unmappedTargetPolicy=ERROR는 build.gradle의 컴파일 인자로 공통 적용된다(BE-10).
 */
@Mapper
public interface VehicleMapper {

    @Mapping(source = "plateNo", target = "plateNumber")
    VehicleResponse toResponse(Vehicle vehicle);
}
