package com.mobility.mseok.global.exception;

import lombok.Getter;

/**
 * 업무 규칙 위반을 알리는 예외. GlobalExceptionHandler가 ErrorCode의 HTTP 상태와 코드로 변환한다.
 */
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String detail) {
        super(detail);
        this.errorCode = errorCode;
    }
}
