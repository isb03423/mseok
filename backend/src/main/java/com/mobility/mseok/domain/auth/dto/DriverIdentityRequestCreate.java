package com.mobility.mseok.domain.auth.dto;

import com.mobility.mseok.domain.auth.enums.DriverIdentityServiceType;

public record DriverIdentityRequestCreate(DriverIdentityServiceType serviceType) {
}
