package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;

public record MafraFacilityRecord(
        String name,
        String address,
        String region,
        BigDecimal latitude,
        BigDecimal longitude,
        String operatingHours,
        String publicContactPhone) {

    // 원본 행 번호는 정렬에 따라 바뀌므로 시설명과 주소를 함께 식별자로 사용한다.
    public String sourceKey() {
        return name.length() + ":" + name + address;
    }
}
