package com.mobility.mseok.domain.auth.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.global.security.UserRole;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    @Query("SELECT u FROM UserAccount u LEFT JOIN FETCH u.facility WHERE u.loginId = :loginId")
    Optional<UserAccount> findWithFacilityByLoginId(@Param("loginId") String loginId);

    @Query("SELECT u FROM UserAccount u LEFT JOIN FETCH u.facility WHERE u.userId = :userId")
    Optional<UserAccount> findWithFacilityByUserId(@Param("userId") Long userId);

    @Query("""
            SELECT u FROM UserAccount u LEFT JOIN FETCH u.facility
            WHERE u.role = :role AND u.userName = :userName AND u.phone = :phone AND u.active = true
            """)
    List<UserAccount> findActiveAdminsByIdentity(@Param("role") UserRole role, @Param("userName") String userName,
            @Param("phone") String phone);

    Optional<UserAccount> findByRoleAndPhone(UserRole role, String phone);
}
