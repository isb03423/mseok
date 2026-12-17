package com.mobility.mseok.domain.auth.service;

import com.mobility.mseok.domain.auth.enums.SmsVerificationPurpose;

/**
 * SMS 인증번호 발송 경계. 1단계 모의 발송에서 실제 문자 연동(Solapi/알리고 등)으로 교체할 때 구현체만 바꾼다.
 */
@FunctionalInterface
public interface SmsCodeSender {

    void send(String normalizedPhone, SmsVerificationPurpose purpose, String verificationCode);
}
