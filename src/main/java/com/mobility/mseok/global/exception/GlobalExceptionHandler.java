package com.mobility.mseok.global.exception;

import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import lombok.extern.slf4j.Slf4j;

/**
 * 모든 오류를 RFC 9457 ProblemDetail + 업무 오류 코드(code)로 응답한다(BE-12).
 * ResponseEntityExceptionHandler를 상속해 Spring MVC 표준 예외(405, 415, 404 등)도 같은 형식으로 맞춘다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String CODE_PROPERTY = "code";
    private static final String ERRORS_PROPERTY = "errors";

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ProblemDetail> handleBusinessException(BusinessException exception) {
        return toResponse(exception.getErrorCode(), exception.getMessage());
    }

    /**
     * Spring Security 필터에서 발생한 인증 실패도 SecurityExceptionHandler를 거쳐 여기로 들어온다.
     * 토큰 자체가 잘못된 경우(OAuth2AuthenticationException)는 프론트엔드가 재로그인·재발급을 판단할 수 있도록 구분한다.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthenticationException(AuthenticationException exception) {
        ErrorCode errorCode = exception instanceof OAuth2AuthenticationException
                ? ErrorCode.INVALID_TOKEN
                : ErrorCode.UNAUTHORIZED;
        return toResponse(errorCode, errorCode.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDeniedException(AccessDeniedException exception) {
        return toResponse(ErrorCode.ACCESS_DENIED, ErrorCode.ACCESS_DENIED.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpectedException(Exception exception) {
        // 상세 원인은 서버 로그에만 남기고 클라이언트에는 내부 정보를 노출하지 않는다.
        log.error("처리되지 않은 예외", exception);
        return toResponse(ErrorCode.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_SERVER_ERROR.getMessage());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldErrorDetail> errors = exception.getFieldErrors().stream()
                .map(error -> new FieldErrorDetail(error.getField(), error.getDefaultMessage()))
                .toList();
        ProblemDetail body = exception.getBody();
        body.setDetail(ErrorCode.INVALID_INPUT.getMessage());
        body.setProperty(CODE_PROPERTY, ErrorCode.INVALID_INPUT.name());
        body.setProperty(ERRORS_PROPERTY, errors);
        return handleExceptionInternal(exception, body, headers, status, request);
    }

    /**
     * Spring MVC 표준 예외에는 업무 코드가 없으므로 HTTP 상태 이름(예: METHOD_NOT_ALLOWED)을 code로 채운다.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(exception, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problemDetail && !hasCode(problemDetail)) {
            HttpStatus status = HttpStatus.resolve(statusCode.value());
            problemDetail.setProperty(CODE_PROPERTY, status != null ? status.name() : "ERROR");
        }
        return response;
    }

    private boolean hasCode(ProblemDetail problemDetail) {
        return problemDetail.getProperties() != null && problemDetail.getProperties().containsKey(CODE_PROPERTY);
    }

    private ResponseEntity<ProblemDetail> toResponse(ErrorCode errorCode, String detail) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(errorCode.getStatus(), detail);
        problemDetail.setProperty(CODE_PROPERTY, errorCode.name());
        return ResponseEntity.status(errorCode.getStatus()).body(problemDetail);
    }

    private record FieldErrorDetail(String field, String message) {
    }
}
