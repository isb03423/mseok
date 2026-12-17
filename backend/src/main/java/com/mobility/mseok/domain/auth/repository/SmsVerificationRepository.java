package com.mobility.mseok.domain.auth.repository;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mobility.mseok.domain.auth.entity.SmsVerification;

public interface SmsVerificationRepository extends JpaRepository<SmsVerification, String> {

    Optional<SmsVerification> findTopByPhoneOrderByCreatedAtDesc(String phone);

    long countByPhoneAndCreatedAtAfter(String phone, OffsetDateTime since);
}
