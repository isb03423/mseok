package com.mobility.mseok.domain.vehicle.enums;

/**
 * 차량 등록 상태(DB 테이블 정의서 v3). 방역 판정 시 ACTIVE가 아니면 미등록과 동일하게 확인 필요로 처리한다.
 */
public enum VehicleStatus {

    ACTIVE,
    SUSPENDED,
    CANCELLED
}
