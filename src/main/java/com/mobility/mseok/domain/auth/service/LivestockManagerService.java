package com.mobility.mseok.domain.auth.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.auth.dto.AdminHubChoiceResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerListResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerRequest;
import com.mobility.mseok.domain.auth.dto.LivestockManagerResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerUpdateRequest;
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

/**
 * 통합관리자의 축산관계시설 관리자 사전 등록·변경.
 */
@Service
@RequiredArgsConstructor
public class LivestockManagerService {

    private static final String DUPLICATE_PHONE_MESSAGE = "이미 등록된 휴대전화 번호입니다.";

    private final UserAccountRepository accounts;
    private final FacilityRepository facilities;
    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    @Transactional(readOnly = true)
    public LivestockManagerListResponse list(int page, int size) {
        PageInfo.offset(page, size);
        var result = accounts.findAdmins(List.of(UserRole.LIVESTOCK_ADMIN),
                PageRequest.of(page, size, Sort.by("userId")));
        return new LivestockManagerListResponse(result.map(LivestockManagerService::toResponse).getContent(),
                PageInfo.of(page, size, result.getTotalElements()));
    }

    @Transactional(readOnly = true)
    public List<AdminHubChoiceResponse> facilities() {
        return facilities.findAllByFacilityTypeAndActiveTrueOrderByFacilityNameAscFacilityIdAsc(
                FacilityType.LIVESTOCK_FACILITY).stream()
                .map(facility -> new AdminHubChoiceResponse(facility.getFacilityId(),
                        facility.getFacilityName(), facility.getRegion()))
                .toList();
    }

    @Transactional
    public LivestockManagerResponse create(LivestockManagerRequest request) {
        Facility facility = activeLivestockFacility(request.facilityId());
        if (accounts.findByRoleAndPhone(UserRole.LIVESTOCK_ADMIN, request.phone()).isPresent()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT, DUPLICATE_PHONE_MESSAGE);
        }
        UserAccount manager = UserAccount.builder()
                .userName(request.userName().trim())
                .phone(request.phone())
                .role(UserRole.LIVESTOCK_ADMIN)
                .facility(facility)
                .organizationName(facility.getFacilityName())
                .build();
        try {
            return toResponse(accounts.saveAndFlush(manager));
        } catch (DataIntegrityViolationException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConstraintViolationException violation
                        && "uk_user_account_livestock_phone".equalsIgnoreCase(violation.getConstraintName())) {
                    throw new BusinessException(ErrorCode.STATE_CONFLICT, DUPLICATE_PHONE_MESSAGE);
                }
            }
            throw exception;
        }
    }

    @Transactional
    public LivestockManagerResponse update(long userId, LivestockManagerUpdateRequest request) {
        UserAccount manager = accounts.findLockedByUserId(userId)
                .filter(user -> user.getRole() == UserRole.LIVESTOCK_ADMIN)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        Long oldFacilityId = manager.getFacility().getFacilityId();
        boolean facilityChanged = request.facilityId() != null
                && !Objects.equals(oldFacilityId, request.facilityId());
        boolean active = request.active() == null ? manager.isActive() : request.active();
        boolean deactivated = manager.isActive() && !active;
        // 담당 시설이 이미 비활성화됐어도 사용 중지는 할 수 있어야 한다.
        Facility facility = facilityChanged || (active && !manager.isActive())
                ? activeLivestockFacility(facilityChanged ? request.facilityId() : oldFacilityId)
                : manager.getFacility();
        manager.changeLivestockAssignment(facility, active);
        // 토큰 폐기 쿼리가 영속성 컨텍스트를 비우므로 응답을 먼저 만든다.
        LivestockManagerResponse response = toResponse(manager);
        if (facilityChanged || deactivated) {
            refreshTokens.revokeAllActiveByUserId(userId, OffsetDateTime.now(clock));
        }
        return response;
    }

    private Facility activeLivestockFacility(long facilityId) {
        return facilities.findById(facilityId)
                .filter(Facility::isActive)
                .filter(facility -> facility.getFacilityType() == FacilityType.LIVESTOCK_FACILITY)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT, "활성 축산관계시설을 선택해 주세요."));
    }

    private static LivestockManagerResponse toResponse(UserAccount manager) {
        Facility facility = manager.getFacility();
        return new LivestockManagerResponse(manager.getUserId(), manager.getUserName(),
                manager.getPhone(), facility.getFacilityId(), facility.getFacilityName(), manager.isActive());
    }
}
