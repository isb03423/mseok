package com.mobility.mseok.domain.facility.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;

public interface FacilityRepository extends JpaRepository<Facility, Long> {
    List<Facility> findAllByFacilityTypeAndActiveTrueOrderByFacilityNameAscFacilityIdAsc(FacilityType facilityType);
}
