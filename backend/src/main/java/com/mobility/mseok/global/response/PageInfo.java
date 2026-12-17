
package com.mobility.mseok.global.response;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

public record PageInfo(int page, int size, long totalElements, long totalPages) {

    public static long offset(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "페이지 크기는 1~100이고 페이지 번호는 0 이상입니다.");
        }
        return (long) page * size;
    }

    public static PageInfo of(int page, int size, long total) {
        return new PageInfo(page, size, total, (total + size - 1) / size);
    }
}
