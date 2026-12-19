package com.mobility.mseok.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminProfileUpdateRequest(
        @NotBlank @Size(max = 50) String userName,
        @NotBlank @Pattern(regexp = "010[0-9]{8}") String phone) {
}
