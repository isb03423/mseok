package com.mobility.mseok.domain.auth.repository;

import java.util.Collection;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.global.security.UserRole;

import jakarta.persistence.LockModeType;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserAccount u WHERE u.loginId = :loginId")
    Optional<UserAccount> findLockedByLoginId(@Param("loginId") String loginId);

    @Query("SELECT u FROM UserAccount u LEFT JOIN FETCH u.facility WHERE u.userId = :userId")
    Optional<UserAccount> findWithFacilityByUserId(@Param("userId") Long userId);

    @Query(value = """
            SELECT u FROM UserAccount u LEFT JOIN FETCH u.facility WHERE u.role IN :roles
            """, countQuery = "SELECT COUNT(u) FROM UserAccount u WHERE u.role IN :roles")
    Page<UserAccount> findAdmins(@Param("roles") Collection<UserRole> roles, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserAccount u WHERE u.userId = :userId")
    Optional<UserAccount> findLockedByUserId(@Param("userId") Long userId);

    boolean existsByLoginId(String loginId);

    Optional<UserAccount> findByRoleAndPhone(UserRole role, String phone);
}
