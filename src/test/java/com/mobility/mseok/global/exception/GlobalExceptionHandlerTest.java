package com.mobility.mseok.global.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.SecurityConfig;
import com.mobility.mseok.global.security.SecurityExceptionHandler;
import com.mobility.mseok.global.security.UserRole;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/**
 * 업무 오류, 입력값 검증 실패, 내부 예외, Spring MVC 표준 예외의 ProblemDetail 응답을 검증한다(BE-12).
 */
@WebMvcTest(controllers = GlobalExceptionHandlerTest.TestController.class)
@Import({SecurityConfig.class, JwtTokenProvider.class, SecurityExceptionHandler.class, GlobalExceptionHandler.class,
        GlobalExceptionHandlerTest.TestController.class})
@ActiveProfiles("test")
class GlobalExceptionHandlerTest {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void businessExceptionReturnsProblemDetailWithCode() throws Exception {
        mockMvc.perform(get("/api/test/errors/business")
                .header(HttpHeaders.AUTHORIZATION, bearerToken()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("담당 시설이 아닙니다."));
    }

    @Test
    void validationFailureReturnsFieldErrors() throws Exception {
        mockMvc.perform(post("/api/test/errors/validate")
                .header(HttpHeaders.AUTHORIZATION, bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plateNumber\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.errors[0].field").value("plateNumber"));
    }

    @Test
    void unexpectedExceptionHidesInternalMessage() throws Exception {
        mockMvc.perform(get("/api/test/errors/unexpected")
                .header(HttpHeaders.AUTHORIZATION, bearerToken()))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.detail", not(containsString("secret-sql-error"))));
    }

    @Test
    void methodNotAllowedIncludesHttpStatusNameAsCode() throws Exception {
        mockMvc.perform(post("/api/test/errors/business")
                .header(HttpHeaders.AUTHORIZATION, bearerToken()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    private String bearerToken() {
        return "Bearer " + jwtTokenProvider.issueAccessToken(1L, UserRole.DRIVER);
    }

    @RestController
    static class TestController {

        @GetMapping("/api/test/errors/business")
        void business() {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "담당 시설이 아닙니다.");
        }

        @PostMapping("/api/test/errors/validate")
        void validate(@Valid @RequestBody SampleRequest request) {
        }

        @GetMapping("/api/test/errors/unexpected")
        void unexpected() {
            throw new RuntimeException("secret-sql-error");
        }
    }

    record SampleRequest(@NotBlank String plateNumber) {
    }
}
