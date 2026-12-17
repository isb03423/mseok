package com.mobility.mseok.domain.auth.service;

import java.time.Clock;
import java.time.OffsetDateTime;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.auth.dto.AdminLoginRequest;
import com.mobility.mseok.domain.auth.dto.AdminLoginResponse;
import com.mobility.mseok.domain.auth.dto.AuthUserResponse;
import com.mobility.mseok.domain.auth.dto.LogoutRequest;
import com.mobility.mseok.domain.auth.dto.TokenRefreshRequest;
import com.mobility.mseok.domain.auth.dto.TokenResponse;
import com.mobility.mseok.domain.auth.entity.RefreshToken;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.JwtTokenProvider;

import lombok.RequiredArgsConstructor;

/**
 * 관리자 로그인·토큰 재발급·로그아웃·내 정보 조회(AUTH-01 ~ AUTH-04).
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserAccountRepository userAccountRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final Clock clock;

    @Transactional
    public AdminLoginResponse loginAdmin(AdminLoginRequest request) {
        String loginId = request.loginId().trim();
        UserAccount user = userAccountRepository.findWithFacilityByLoginId(loginId)
                .filter(UserAccount::isAdmin)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CREDENTIALS));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (!user.isActive()) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        user.recordLogin(now);
        TokenResponse tokens = issueAndPersistTokens(user, now);
        return new AdminLoginResponse(tokens.accessToken(), tokens.refreshToken(), tokens.expiresIn(),
                toUserResponse(user));
    }

    @Transactional
    public TokenResponse refreshToken(TokenRefreshRequest request) {
        Long userId = jwtTokenProvider.parseRefreshToken(request.refreshToken());
        OffsetDateTime now = OffsetDateTime.now(clock);

        String tokenHash = AuthCryptoSupport.sha256Hex(request.refreshToken());
        RefreshToken stored = refreshTokenRepository.findByTokenHash(tokenHash)
                .filter(token -> token.getUserId().equals(userId) && token.isUsable(now))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_TOKEN));

        UserAccount user = userAccountRepository.findById(userId)
                .filter(UserAccount::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_TOKEN));

        // 토큰 회전: 사용한 Refresh 토큰은 즉시 폐기하고 새 쌍을 발급한다.
        stored.revoke(now);
        return issueAndPersistTokens(user, now);
    }

    @Transactional
    public void logout(Long userId, LogoutRequest request) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
            String tokenHash = AuthCryptoSupport.sha256Hex(request.refreshToken());
            refreshTokenRepository.findByTokenHash(tokenHash)
                    .filter(token -> token.getUserId().equals(userId))
                    .ifPresent(token -> token.revoke(now));
            return;
        }
        refreshTokenRepository.revokeAllActiveByUserId(userId, now);
    }

    @Transactional
    public void revokeBrowserRefreshToken(String refreshToken) {
        // 브라우저는 액세스 토큰이 만료된 경우에도 자신이 가진 재발급 쿠키 한 건을 폐기할 수 있다.
        String tokenHash = AuthCryptoSupport.sha256Hex(refreshToken);
        OffsetDateTime now = OffsetDateTime.now(clock);
        refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(token -> token.revoke(now));
    }

    @Transactional(readOnly = true)
    public AuthUserResponse getCurrentUser(Long userId) {
        UserAccount user = userAccountRepository.findWithFacilityByUserId(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (!user.isActive()) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }
        return toUserResponse(user);
    }

    TokenResponse issueAndPersistTokens(UserAccount user, OffsetDateTime now) {
        String accessToken = jwtTokenProvider.issueAccessToken(user.getUserId(), user.getRole());
        String refreshToken = jwtTokenProvider.issueRefreshToken(user.getUserId());
        OffsetDateTime refreshExpiresAt = now.plus(jwtTokenProvider.refreshTokenExpiration());

        refreshTokenRepository.save(new RefreshToken(user.getUserId(), AuthCryptoSupport.sha256Hex(refreshToken),
                refreshExpiresAt, now));
        return new TokenResponse(accessToken, refreshToken, jwtTokenProvider.accessTokenExpirationSeconds());
    }

    private AuthUserResponse toUserResponse(UserAccount user) {
        Facility facility = user.getFacility();
        Long facilityId = facility != null ? facility.getFacilityId() : null;
        String facilityName = facility != null ? facility.getFacilityName() : null;
        String organizationName = user.getOrganizationName() != null ? user.getOrganizationName() : facilityName;
        return new AuthUserResponse(user.getUserId(), user.getLoginId(), user.getUserName(), user.getRole(), facilityId,
                facilityName, organizationName);
    }
}
