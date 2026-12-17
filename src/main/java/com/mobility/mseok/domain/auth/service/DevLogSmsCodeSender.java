package com.mobility.mseok.domain.auth.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.mobility.mseok.domain.auth.enums.SmsVerificationPurpose;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/**
 * 1단계 로컬·개발용 모의 SMS 발송기.
 * shortcut: 실제 문자 사업자 연동 전까지 외부 발송 대신 모의 발송 요청만 기록한다. 운영 배포 전 실제 SMS 구현체로 교체한다.
 */
@Slf4j
@Component
public class DevLogSmsCodeSender implements SmsCodeSender {

    private final boolean mockSmsEnabled;

    public DevLogSmsCodeSender(@Value("${app.auth.mock-sms-enabled:false}") boolean mockSmsEnabled) {
        this.mockSmsEnabled = mockSmsEnabled;
    }

    @Override
    public void send(String normalizedPhone, SmsVerificationPurpose purpose, String verificationCode) {
        if (!mockSmsEnabled) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE, "SMS 발송 서비스가 구성되지 않았습니다.");
        }
        log.info("모의 SMS 인증번호 발송 요청: purpose={}, phone={}", purpose, AuthCryptoSupport.maskPhone(normalizedPhone));

    }
}
