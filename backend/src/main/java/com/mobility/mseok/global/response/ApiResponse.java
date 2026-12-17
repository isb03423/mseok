package com.mobility.mseok.global.response;

/**
 * 정상 응답 공통 형식(BE-12). 오류 응답은 이 형식으로 감싸지 않고 ProblemDetail을 사용한다.
 */
public record ApiResponse<T>(String code, String message, T data) {

    private static final String SUCCESS_CODE = "SUCCESS";
    private static final String SUCCESS_MESSAGE = "정상적으로 처리되었습니다.";

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(SUCCESS_CODE, SUCCESS_MESSAGE, data);
    }
}
