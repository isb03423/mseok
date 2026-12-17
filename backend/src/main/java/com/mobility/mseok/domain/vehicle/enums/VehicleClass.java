package com.mobility.mseok.domain.vehicle.enums;

import java.util.Locale;

import lombok.RequiredArgsConstructor;

/**
 * 등록 차량 차종 구분(vehicle.vehicle_class).
 * 코드 저장값과 화면 표시용 한국어 명칭을 함께 관리한다.
 */
@RequiredArgsConstructor
public enum VehicleClass {

    TRUCK("화물차"),
    VAN("승합차"),
    TRAILER("트레일러"),
    SPECIAL("특수차"),
    SEDAN("승용차"),
    SUV("SUV"),
    BUS("버스"),
    OTHER("기타");

    private final String description;

    /**
     * 영문 코드 또는 한국어 명칭을 저장된 차종 코드로 정규화한다.
     * 정의되지 않은 기존 문자열 값은 그대로 유지한다.
     */
    public static String normalizeCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (VehicleClass vehicleClass : values()) {
            if (vehicleClass.name().equals(upper) || vehicleClass.description.equals(trimmed)) {
                return vehicleClass.name();
            }
        }
        return trimmed;
    }
}
