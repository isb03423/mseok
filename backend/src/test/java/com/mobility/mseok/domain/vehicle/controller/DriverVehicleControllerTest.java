package com.mobility.mseok.domain.vehicle.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.mobility.mseok.domain.vehicle.dto.MyVehiclesResponse;
import com.mobility.mseok.domain.vehicle.dto.VehicleRegisterRequest;
import com.mobility.mseok.domain.vehicle.dto.VehicleResponse;
import com.mobility.mseok.domain.vehicle.enums.VehicleStatus;
import com.mobility.mseok.domain.vehicle.enums.VehicleType;
import com.mobility.mseok.domain.vehicle.service.DriverVehicleService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.exception.GlobalExceptionHandler;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.SecurityConfig;
import com.mobility.mseok.global.security.SecurityExceptionHandler;
import com.mobility.mseok.global.security.UserRole;

@WebMvcTest(controllers = DriverVehicleController.class)
@Import({SecurityConfig.class, JwtTokenProvider.class, SecurityExceptionHandler.class, GlobalExceptionHandler.class})
@ActiveProfiles("test")
class DriverVehicleControllerTest {

    private static final String BASE_PATH = "/api/me/vehicles";
    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private DriverVehicleService driverVehicleService;

    @Test
    void driverCanCheckOwnVehicles() throws Exception {
        VehicleResponse vehicle = sampleVehicle();
        when(driverVehicleService.getMyVehicles(1L, "12가3456"))
                .thenReturn(new MyVehiclesResponse(true, List.of(vehicle)));

        mockMvc.perform(get(BASE_PATH)
                .param("plateNumber", "12가3456")
                .header(HttpHeaders.AUTHORIZATION, bearer(1L, UserRole.DRIVER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.vehicles[0].vehicleId").value(100))
                .andExpect(jsonPath("$.data.vehicles[0].plateNumber").value("12가3456"));
    }

    @Test
    void unauthenticatedRequestIsUnauthorized() throws Exception {
        mockMvc.perform(get(BASE_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void nonDriverRoleIsForbidden() throws Exception {
        mockMvc.perform(get(BASE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(2L, UserRole.HUB_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void driverCanRegisterOwnVehicle() throws Exception {
        when(driverVehicleService.registerMyVehicle(eq(1L), any(VehicleRegisterRequest.class)))
                .thenReturn(sampleVehicle());

        mockMvc.perform(post(BASE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(1L, UserRole.DRIVER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plateNumber\":\"12 가 3456\",\"vehicleType\":\"VT01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.vehicleId").value(100))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void registerWithMissingRequiredFieldsReturnsBadRequest() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(1L, UserRole.DRIVER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plateNumber\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void registerDuplicatePlateReturnsConflict() throws Exception {
        when(driverVehicleService.registerMyVehicle(eq(1L), any(VehicleRegisterRequest.class)))
                .thenThrow(new BusinessException(ErrorCode.VEHICLE_ALREADY_EXISTS));

        mockMvc.perform(post(BASE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(1L, UserRole.DRIVER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plateNumber\":\"12가3456\",\"vehicleType\":\"VT01\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VEHICLE_ALREADY_EXISTS"));
    }

    @Test
    void controlAdminCannotRegisterDriverVehicle() throws Exception {
        mockMvc.perform(post(BASE_PATH)
                .header(HttpHeaders.AUTHORIZATION, bearer(3L, UserRole.CONTROL_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plateNumber\":\"12가3456\",\"vehicleType\":\"VT01\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    private String bearer(Long userId, UserRole role) {
        return "Bearer " + jwtTokenProvider.issueAccessToken(userId, role);
    }

    private VehicleResponse sampleVehicle() {
        return new VehicleResponse(100L, "12가3456", VehicleType.VT01, null, null, VehicleStatus.ACTIVE,
                OffsetDateTime.of(2026, 12, 11, 12, 0, 0, 0, ZoneOffset.ofHours(9)), null);
    }
}
