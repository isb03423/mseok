package com.mobility.mseok.domain.auth.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.auth.dto.AdminHubChoiceResponse;
import com.mobility.mseok.domain.auth.dto.AdminPasswordChangeRequest;
import com.mobility.mseok.domain.auth.dto.AdminProfileUpdateRequest;
import com.mobility.mseok.domain.auth.dto.AdminRoleChangeRequest;
import com.mobility.mseok.domain.auth.dto.AdminUserCreateRequest;
import com.mobility.mseok.domain.auth.dto.AdminUserListResponse;
import com.mobility.mseok.domain.auth.dto.AuthUserResponse;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.UserRole;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AdminAccountService {

    private final UserAccountRepository accounts;
    private final FacilityRepository facilities;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AdminUserListResponse list(int page, int size) {
        PageInfo.offset(page, size);
        var result = accounts.findAdmins(List.of(UserRole.CONTROL_ADMIN, UserRole.HUB_ADMIN),
                PageRequest.of(page, size, Sort.by("userId")));
        return new AdminUserListResponse(result.map(AuthService::toUserResponse).getContent(),
                PageInfo.of(page, size, result.getTotalElements()));
    }

    @Transactional(readOnly = true)
    public List<AdminHubChoiceResponse> hubs() {
        return facilities.findAllByFacilityTypeAndActiveTrueOrderByFacilityNameAscFacilityIdAsc(
                FacilityType.DISINFECTION_HUB).stream()
                .map(facility -> new AdminHubChoiceResponse(facility.getFacilityId(),
                        facility.getFacilityName(), facility.getRegion()))
                .toList();
    }

    @Transactional
    public AuthUserResponse create(AdminUserCreateRequest request) {
        String loginId = request.loginId().trim();
        if (accounts.existsByLoginId(loginId)) {
            throw new BusinessException(ErrorCode.LOGIN_ID_ALREADY_EXISTS);
        }
        Facility facility = resolveFacility(request.role(), request.facilityId());
        String organization = facility == null ? request.organizationName() : facility.getFacilityName();
        if (organization == null || organization.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "소속 기관을 입력해 주세요.");
        }
        UserAccount user = UserAccount.builder()
                .loginId(loginId)
                .userName(request.userName().trim())
                .phone(request.phone())
                .role(request.role())
                .facility(facility)
                .organizationName(organization.trim())
                .passwordHash(encodePassword(request.password()))
                .build();
        try {
            return AuthService.toUserResponse(accounts.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConstraintViolationException violation
                        && "uk_user_account_login_id".equalsIgnoreCase(violation.getConstraintName())) {
                    throw new BusinessException(ErrorCode.LOGIN_ID_ALREADY_EXISTS);
                }
            }
            throw exception;
        }
    }

    @Transactional
    public AuthUserResponse changeRole(long actorId, long targetId, AdminRoleChangeRequest request) {
        if (actorId == targetId) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "현재 계정의 권한은 변경할 수 없습니다.");
        }
        UserAccount user = accounts.findLockedByUserId(targetId)
                .filter(UserAccount::isAdmin)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        Facility facility = resolveFacility(request.role(), request.facilityId());
        Long oldFacilityId = user.getFacility() == null ? null : user.getFacility().getFacilityId();
        if (user.getRole() == request.role() && Objects.equals(oldFacilityId, request.facilityId())) {
            return AuthService.toUserResponse(user);
        }
        String organization = facility == null ? user.getOrganizationName() : facility.getFacilityName();
        user.changeAdminRole(request.role(), facility, organization);
        AuthUserResponse response = AuthService.toUserResponse(user);
        refreshTokens.revokeAllActiveByUserId(targetId, OffsetDateTime.now(clock));
        return response;
    }

    @Transactional
    public AuthUserResponse updateProfile(long userId, String role, AdminProfileUpdateRequest request) {
        UserAccount user = lockedAdmin(userId, role);
        user.updateProfile(request.userName().trim(), request.phone());
        return AuthService.toUserResponse(user);
    }

    @Transactional
    public void changePassword(long userId, String role, AdminPasswordChangeRequest request) {
        UserAccount user = lockedAdmin(userId, role);
        if (request.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_MISMATCH);
        }
        user.changePasswordHash(encodePassword(request.newPassword()));
        refreshTokens.revokeAllActiveByUserId(userId, OffsetDateTime.now(clock));
    }

    private UserAccount lockedAdmin(long userId, String role) {
        return accounts.findLockedByUserId(userId)
                .filter(UserAccount::isAdmin)
                .filter(UserAccount::isActive)
                .filter(user -> user.getRole().name().equals(role))
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCESS_DENIED));
    }

    private Facility resolveFacility(UserRole role, Long facilityId) {
        if (role == UserRole.CONTROL_ADMIN && facilityId == null) {
            return null;
        }
        if (role != UserRole.HUB_ADMIN || facilityId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "올바른 관리 권한과 담당 시설을 선택해 주세요.");
        }
        return facilities.findById(facilityId)
                .filter(Facility::isActive)
                .filter(facility -> facility.getFacilityType() == FacilityType.DISINFECTION_HUB)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT, "활성 거점소독시설을 선택해 주세요."));
    }

    private String encodePassword(String password) {
        AuthCryptoSupport.validatePasswordBytes(password);
        return passwordEncoder.encode(password);
    }
}
