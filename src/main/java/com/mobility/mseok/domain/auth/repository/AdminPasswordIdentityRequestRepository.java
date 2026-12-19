package com.mobility.mseok.domain.auth.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.mobility.mseok.domain.auth.entity.AdminPasswordIdentityRequest;

import jakarta.persistence.LockModeType;

public interface AdminPasswordIdentityRequestRepository extends JpaRepository<AdminPasswordIdentityRequest, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AdminPasswordIdentityRequest> findByAuthRequestId(String authRequestId);
}
