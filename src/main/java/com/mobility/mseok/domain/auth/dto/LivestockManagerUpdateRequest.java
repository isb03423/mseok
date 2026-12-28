package com.mobility.mseok.domain.auth.dto;

/** 보내지 않은(null) 항목은 바꾸지 않는다. */
public record LivestockManagerUpdateRequest(Long facilityId, Boolean active) {
}
