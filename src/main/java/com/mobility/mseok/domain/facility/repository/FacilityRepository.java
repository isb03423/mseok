package com.mobility.mseok.domain.facility.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mobility.mseok.domain.facility.entity.Facility;

public interface FacilityRepository extends JpaRepository<Facility, Long> {
}
