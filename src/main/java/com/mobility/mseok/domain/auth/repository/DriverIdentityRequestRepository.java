package com.mobility.mseok.domain.auth.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.mobility.mseok.domain.auth.entity.DriverIdentityRequest;

import jakarta.persistence.LockModeType;

public interface DriverIdentityRequestRepository extends JpaRepository<DriverIdentityRequest, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DriverIdentityRequest> findByAuthRequestId(String authRequestId);
}
