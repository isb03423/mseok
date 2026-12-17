package com.mobility.mseok.domain.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

/**
 * 인증 도메인 공통 해시·난수·전화번호 정규화·마스킹 유틸리티.
 */
public final class AuthCryptoSupport {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern MOBILE_PHONE_PATTERN = Pattern.compile("^01[016789]\\d{7,8}$");
    private static final int OPAQUE_TOKEN_BYTES = 32;

    private AuthCryptoSupport() {
    }

    public static String sha256Hex(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 알고리즘을 사용할 수 없습니다.", exception);
        }
    }

    public static String generateSixDigitCode() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    public static String generateOpaqueToken() {
        byte[] bytes = new byte[OPAQUE_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String normalizePhone(String rawPhone) {
        if (rawPhone == null) {
            throw new BusinessException(ErrorCode.INVALID_PHONE_NUMBER);
        }
        String digits = rawPhone.replaceAll("[\\s-]", "");
        if (digits.startsWith("+82")) {
            digits = "0" + digits.substring(3);
        } else if (digits.startsWith("82") && (digits.length() == 11 || digits.length() == 12)) {
            digits = "0" + digits.substring(2);
        }
        if (!MOBILE_PHONE_PATTERN.matcher(digits).matches()) {
            throw new BusinessException(ErrorCode.INVALID_PHONE_NUMBER);
        }
        return digits;
    }

    public static String maskLoginId(String loginId) {
        if (loginId == null || loginId.isEmpty()) {
            return "***";
        }
        int visibleLength = Math.min(5, Math.max(1, loginId.length() / 2));
        return loginId.substring(0, visibleLength) + "***";
    }

    public static String maskPhone(String normalizedPhone) {
        if (normalizedPhone == null || normalizedPhone.length() < 10) {
            return "***";
        }
        String prefix = normalizedPhone.substring(0, 3);
        String suffix = normalizedPhone.substring(normalizedPhone.length() - 4);
        String middleMask = normalizedPhone.length() == 11 ? "****" : "***";
        return prefix + "-" + middleMask + "-" + suffix;
    }
}
