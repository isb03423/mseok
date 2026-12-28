package com.mobility.mseok.domain.vehicle.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.mobility.mseok.domain.vehicle.dto.TravelFacilitiesResponse;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanService;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanStream;
import com.mobility.mseok.global.exception.GlobalExceptionHandler;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.SecurityConfig;
import com.mobility.mseok.global.security.SecurityExceptionHandler;
import com.mobility.mseok.global.security.UserRole;

@WebMvcTest(controllers = DriverTravelPlanController.class)
@Import({SecurityConfig.class, JwtTokenProvider.class, SecurityExceptionHandler.class, GlobalExceptionHandler.class})
@ActiveProfiles("test")
class DriverTravelPlanControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private DriverTravelPlanService service;

    @MockitoBean
    private DriverTravelPlanStream stream;

    @Test
    void driverCanListTravelFacilities() throws Exception {
        when(service.facilities()).thenReturn(new TravelFacilitiesResponse(
                List.of(new TravelFacilitiesResponse.Choice(1L, "합성 거점", "지역")), List.of()));

        mockMvc.perform(get("/api/me/travel-facilities").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.DRIVER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.origins[0].facilityName").value("합성 거점"))
                .andExpect(jsonPath("$.data.destinations").isEmpty());
    }

    @Test
    void facilitiesAreDriverOnly() throws Exception {
        mockMvc.perform(get("/api/me/travel-facilities")
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.LIVESTOCK_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"{}", "{\"originFacilityId\":1}", "{\"destinationFacilityId\":2}"})
    void missingFacilityReturns400(String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/me/vehicles/100/travel-plan")
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.DRIVER)).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                // 본문 자체가 없으면 업무 코드 대신 HTTP 상태 이름이 내려온다.
                .andExpect(jsonPath("$.code").value(body == null ? "BAD_REQUEST" : "INVALID_INPUT"));
        verifyNoInteractions(service);
    }

    private String bearer(UserRole role) {
        return "Bearer " + jwtTokenProvider.issueAccessToken(1L, role);
    }
}
