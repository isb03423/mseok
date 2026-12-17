package com.mobility.mseok.domain.vehicle;

import java.util.regex.Pattern;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

/**
 * 차량번호 정규화 및 형식 검증(BE-24). 수동 입력과 향후 OCR 인식 결과에 동일한 기준을 적용한다.
 * 공백을 제거한 뒤 일반 번호판(12가3456, 123가4567)과 지역 번호판(경기80아1234) 형식을 허용한다.
 */
public final class PlateNumberNormalizer {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern PLATE_PATTERN = Pattern.compile("^([가-힣]{2})?\\d{2,3}[가-힣]\\d{4}$");

    private PlateNumberNormalizer() {
    }

    public static String normalize(String rawPlateNumber) {
        if (rawPlateNumber == null) {
            return "";
        }
        return WHITESPACE.matcher(rawPlateNumber).replaceAll("");
    }

    public static String normalizeAndValidate(String rawPlateNumber) {
        String normalized = normalize(rawPlateNumber);
        if (!PLATE_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException(ErrorCode.INVALID_PLATE_NUMBER);
        }
        return normalized;
    }
}
