package com.mobility.mseok.domain.auth.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.mobility.mseok.domain.auth.entity.LivestockIdentityRequest;

import jakarta.persistence.LockModeType;

public interface LivestockIdentityRequestRepository extends JpaRepository<LivestockIdentityRequest, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<LivestockIdentityRequest> findByAuthRequestId(String authRequestId);
}
