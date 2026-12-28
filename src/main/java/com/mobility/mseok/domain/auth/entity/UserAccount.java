package com.mobility.mseok.domain.auth.entity;

import java.time.OffsetDateTime;

import org.hibernate.annotations.DynamicUpdate;

import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.global.entity.BaseEntity;
import com.mobility.mseok.global.security.UserRole;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 사용자 계정(정부 관리자, 거점소독시설 관리자, 축산관계시설 관리자, 본인인증 운전자).
 */
@Getter
@Entity
@DynamicUpdate
@Table(name = "user_account")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserAccount extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "login_id", length = 50, unique = true)
    private String loginId;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(name = "user_name", nullable = false, length = 50)
    private String userName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    private UserRole role;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "facility_id")
    private Facility facility;

    @Column(name = "organization_name", length = 100)
    private String organizationName;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "last_login_at")
    private OffsetDateTime lastLoginAt;

    @Builder
    private UserAccount(String loginId, String passwordHash, String userName, UserRole role, Facility facility,
            String organizationName, String phone, Boolean active) {
        this.loginId = loginId;
        this.passwordHash = passwordHash;
        this.userName = userName;
        this.role = role;
        this.facility = facility;
        this.organizationName = organizationName;
        this.phone = phone;
        this.active = active == null || active;
    }

    public boolean isAdmin() {
        return role == UserRole.HUB_ADMIN || role == UserRole.CONTROL_ADMIN;
    }

    public void recordLogin(OffsetDateTime loginAt) {
        this.lastLoginAt = loginAt;
    }

    public void changePasswordHash(String encodedPassword) {
        this.passwordHash = encodedPassword;
    }

    public void updateProfile(String userName, String phone) {
        this.userName = userName;
        this.phone = phone;
    }

    public void changeAdminRole(UserRole role, Facility facility, String organizationName) {
        this.role = role;
        this.facility = facility;
        this.organizationName = organizationName;
    }

    public void changeLivestockAssignment(Facility facility, boolean active) {
        this.facility = facility;
        this.organizationName = facility.getFacilityName();
        this.active = active;
    }

    public void updateUserName(String userName) {
        this.userName = userName;
    }
}
