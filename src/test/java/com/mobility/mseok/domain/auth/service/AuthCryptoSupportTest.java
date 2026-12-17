package com.mobility.mseok.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class AuthCryptoSupportTest {

    @Test
    void normalizePhoneStripsHyphensAndSpaces() {
        assertThat(AuthCryptoSupport.normalizePhone("010-1234-5678")).isEqualTo("01012345678");
        assertThat(AuthCryptoSupport.normalizePhone(" 010 123 4567 ")).isEqualTo("0101234567");
        assertThat(AuthCryptoSupport.normalizePhone("+82 10-1234-5678")).isEqualTo("01012345678");
        assertThat(AuthCryptoSupport.normalizePhone("821012345678")).isEqualTo("01012345678");
    }

    @Test
    void normalizePhoneRejectsInvalidFormat() {
        assertThatThrownBy(() -> AuthCryptoSupport.normalizePhone("02-1234-5678"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PHONE_NUMBER);
    }

    @Test
    void maskLoginIdHidesSuffix() {
        assertThat(AuthCryptoSupport.maskLoginId("admin01")).isEqualTo("adm***");
        assertThat(AuthCryptoSupport.maskLoginId("ab")).isEqualTo("a***");
    }

    @Test
    void maskPhoneHidesMiddleDigits() {
        assertThat(AuthCryptoSupport.maskPhone("01012345678")).isEqualTo("010-****-5678");
        assertThat(AuthCryptoSupport.maskPhone("0101234567")).isEqualTo("010-***-4567");
    }

    @Test
    void sha256HexReturns64CharLowercaseHex() {
        String hash = AuthCryptoSupport.sha256Hex("sample-token");
        assertThat(hash).hasSize(64).matches("^[0-9a-f]{64}$");
        assertThat(AuthCryptoSupport.sha256Hex("sample-token")).isEqualTo(hash);
    }
}
