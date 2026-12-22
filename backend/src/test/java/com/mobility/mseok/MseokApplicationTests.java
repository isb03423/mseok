package com.mobility.mseok;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.gps.api-key=")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class MseokApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextLoads() {
    }

    @Test
    void openApiDocsArePublic() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[*].name").isNotEmpty())
                .andExpect(jsonPath("$.tags[*].name", everyItem(matchesPattern(".*[가-힣].*"))))
                .andExpect(jsonPath("$.paths['/api/auth/driver/identity/requests'].post.summary")
                        .value("운전자 본인인증 요청(AUTH-09)"))
                .andExpect(jsonPath("$.paths['/api/auth/browser/{tabId}/driver-verify'].post.summary")
                        .value("운전자 본인인증 확인 및 토큰 발급(AUTH-10)"))
                .andExpect(jsonPath("$.paths['/internal/plate-events'].post.summary")
                        .value("번호판 인식 이벤트 수신 (INT-01)"))
                .andExpect(jsonPath("$.paths['/internal/equipments/{equipmentId}/telemetry'].post.summary")
                        .value("설비 계측값 수신 (INT-07)"))
                .andExpect(jsonPath("$.paths['/internal/gps-tracks'].post.security[0].gpsApiKey").isArray())
                .andExpect(jsonPath("$.components.securitySchemes.gpsApiKey.name").value("X-GPS-API-Key"))
                .andExpect(jsonPath("$.paths['/api/hub/visits'].post.summary").value("차량 방문 등록 및 번호판 정정 (HUB-07)"))
                .andExpect(jsonPath("$.paths['/api/hub/visits/{visitId}'].patch.summary").value("방문 번호판 정정 (HUB-08)"))
                .andExpect(jsonPath("$.paths['/api/hub/visits/{visitId}/disinfection-completion'].post.summary")
                        .value("소독 완료 및 필증 발급 (HUB-10)"))
                .andExpect(jsonPath("$.paths['/api/auth/admin/login']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/auth/token/refresh']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/auth/logout']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/auth/driver/identity/verify']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/admin/disinfection-certificates']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/admin/facilities/{facilityId}']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/hub/disinfection-certificates']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/hub/disinfection-certificates/export']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/hub/plate-recognitions']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/hub/visits/{visitId}/entry-decisions']").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/me/disinfection-certificates/latest']").doesNotHaveJsonPath());
        mockMvc.perform(get("/docs"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/swagger-ui/index.html"));
    }

    @Test
    void gpsIngestRejectsRequestsWhenKeyIsNotConfigured() throws Exception {
        mockMvc.perform(post("/internal/gps-tracks").header("X-GPS-API-Key", "synthetic-key")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

}
