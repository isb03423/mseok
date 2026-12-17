package com.mobility.mseok.global.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 클라이언트가 분기에 사용하는 업무 오류 코드(BE-12). 이름은 API 계약이므로 한 번 공개한 값은 바꾸지 않는다. 도메인별 오류는 기능을 구현하면서 추가한다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    INVALID_PLATE_NUMBER(HttpStatus.BAD_REQUEST, "차량번호 형식이 올바르지 않습니다."),
    INVALID_PHONE_NUMBER(HttpStatus.BAD_REQUEST, "휴대전화 번호 형식이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "유효하지 않거나 만료된 토큰입니다."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "비활성화된 계정입니다. 소속 기관에 문의해 주세요."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "일치하는 계정 정보를 찾을 수 없습니다."),
    SMS_VERIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "인증 요청을 찾을 수 없습니다."),
    SMS_VERIFICATION_EXPIRED(HttpStatus.BAD_REQUEST, "인증번호가 만료되었습니다. 다시 요청해 주세요."),
    SMS_VERIFICATION_MISMATCH(HttpStatus.BAD_REQUEST, "인증번호가 일치하지 않습니다."),
    SMS_VERIFICATION_ATTEMPTS_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "인증번호 입력 횟수를 초과했습니다. 다시 요청해 주세요."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    INVALID_RESET_TOKEN(HttpStatus.BAD_REQUEST, "유효하지 않거나 만료된 비밀번호 재설정 토큰입니다."),
    PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "새 비밀번호와 비밀번호 확인이 일치하지 않습니다."),
    IDENTITY_VERIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "본인인증 요청을 찾을 수 없습니다."),
    IDENTITY_VERIFICATION_EXPIRED(HttpStatus.BAD_REQUEST, "본인인증 요청이 만료되었습니다. 다시 시도해 주세요."),
    IDENTITY_VERIFICATION_FAILED(HttpStatus.BAD_REQUEST, "본인인증이 완료되지 않았습니다."),
    EXTERNAL_AUTH_ERROR(HttpStatus.BAD_GATEWAY, "외부 본인인증 서비스 연동 중 오류가 발생했습니다."),
    VEHICLE_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 등록된 차량번호입니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 리소스를 찾을 수 없습니다."),
    STATE_CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없습니다."),
    POLICY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "적용할 방역 판정 기준이 설정되지 않았습니다."),
    FIELD_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "현장 연계 서비스를 이용할 수 없습니다."),
    PUBLIC_FACILITY_DATA_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "농식품 공공데이터 시설 목록을 가져오지 못했습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String message;
}
