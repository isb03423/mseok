package com.mobility.mseok.domain.vehicle.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mobility.mseok.domain.vehicle.entity.Vehicle;

public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

    List<Vehicle> findAllByOwnerUserIdOrderByVehicleIdDesc(Long ownerUserId);

    Optional<Vehicle> findByOwnerUserIdAndPlateNo(Long ownerUserId, String plateNo);

    boolean existsByPlateNo(String plateNo);
}
