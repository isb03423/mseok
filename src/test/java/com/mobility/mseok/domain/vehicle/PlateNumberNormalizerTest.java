package com.mobility.mseok.domain.vehicle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class PlateNumberNormalizerTest {

    @Test
    void normalizesWhitespaceAndAcceptsValidKoreanPlates() {
        assertThat(PlateNumberNormalizer.normalizeAndValidate("12 가 3456")).isEqualTo("12가3456");
        assertThat(PlateNumberNormalizer.normalizeAndValidate(" 123가 4567 ")).isEqualTo("123가4567");
        assertThat(PlateNumberNormalizer.normalizeAndValidate("경기 80 아 1234")).isEqualTo("경기80아1234");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "1234", "ABC1234", "1가1234", "1234가5678", "12가123", "서울시12가3456"})
    void rejectsInvalidPlateFormat(String invalidPlate) {
        assertThatThrownBy(() -> PlateNumberNormalizer.normalizeAndValidate(invalidPlate))
                .isInstanceOf(BusinessException.class).extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PLATE_NUMBER);
    }

    @Test
    void rejectsNullPlate() {
        assertThatThrownBy(() -> PlateNumberNormalizer.normalizeAndValidate(null)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_PLATE_NUMBER);
    }
}
