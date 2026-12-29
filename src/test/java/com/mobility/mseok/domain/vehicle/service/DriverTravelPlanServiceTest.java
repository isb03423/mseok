package com.mobility.mseok.domain.vehicle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;

import com.mobility.mseok.domain.control.service.GpsTrackIngestService;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.domain.vehicle.dto.TravelFacilitiesResponse;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanResponse;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class DriverTravelPlanServiceTest {

    private final JdbcClient jdbc = mock(JdbcClient.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final DriverTravelPlanService service = new DriverTravelPlanService(jdbc,
            Clock.fixed(Instant.parse("2026-12-23T00:00:00Z"), ZoneOffset.UTC),
            mock(ApplicationEventPublisher.class), mock(GpsTrackIngestService.class), facilities);

    @Test
    @SuppressWarnings("unchecked")
    void startStoresDestinationFacilityId() {
        startable(Optional.empty());
        StatementSpec insert = mock(StatementSpec.class, RETURNS_SELF);
        JdbcClient.MappedQuerySpec<Object> inserted = mock(JdbcClient.MappedQuerySpec.class);
        when(insert.query(any(RowMapper.class))).thenReturn(inserted);
        when(jdbc.sql(contains("INSERT INTO driver_travel_plan"))).thenReturn(insert);

        service.start(30L, 100L, new TravelPlanRequest(1L, 2L));

        verify(insert).param("from", "합성 거점");
        verify(insert).param("to", 2L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void startFillsEmptyRouteOfAutoStartedPlan() {
        startable(Optional.of(activePlan(null, null)));
        StatementSpec update = mock(StatementSpec.class, RETURNS_SELF);
        JdbcClient.MappedQuerySpec<Object> updated = mock(JdbcClient.MappedQuerySpec.class);
        when(update.query(any(RowMapper.class))).thenReturn(updated);
        when(jdbc.sql(contains("route_from = coalesce"))).thenReturn(update);

        service.start(30L, 100L, new TravelPlanRequest(1L, 2L));

        verify(update).param("from", "합성 거점");
        verify(update).param("to", 2L);
        verify(update).param("plan", 5L);
    }

    @Test
    void startWithDifferentRouteOfActivePlanConflicts() {
        startable(Optional.of(activePlan("다른 거점", "다른 농장")));

        assertThatThrownBy(() -> service.start(30L, 100L, new TravelPlanRequest(1L, 2L)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    @ParameterizedTest
    @CsvSource({"DISINFECTION_HUB,false", "LIVESTOCK_FACILITY,true", "CHECKPOINT,true"})
    void originMustBeActiveHub(FacilityType type, boolean active) {
        facility(1L, type, active, "출발");
        facility(2L, FacilityType.LIVESTOCK_FACILITY, true, "도착");

        assertInvalid(new TravelPlanRequest(1L, 2L));
    }

    @ParameterizedTest
    @CsvSource({"LIVESTOCK_FACILITY,false", "DISINFECTION_HUB,true", "CHECKPOINT,true"})
    void destinationMustBeActiveLivestockFacility(FacilityType type, boolean active) {
        facility(1L, FacilityType.DISINFECTION_HUB, true, "출발");
        facility(2L, type, active, "도착");

        assertInvalid(new TravelPlanRequest(1L, 2L));
    }

    @Test
    void facilitiesListsActiveHubsAndLivestockFacilities() {
        Facility hub = facility(1L, FacilityType.DISINFECTION_HUB, true, "거점");
        Facility farm = facility(2L, FacilityType.LIVESTOCK_FACILITY, true, "농장");
        when(facilities.findAllByFacilityTypeAndActiveTrueOrderByFacilityNameAscFacilityIdAsc(
                FacilityType.DISINFECTION_HUB)).thenReturn(List.of(hub));
        when(facilities.findAllByFacilityTypeAndActiveTrueOrderByFacilityNameAscFacilityIdAsc(
                FacilityType.LIVESTOCK_FACILITY)).thenReturn(List.of(farm));

        TravelFacilitiesResponse response = service.facilities();

        assertThat(response.origins()).containsExactly(new TravelFacilitiesResponse.Choice(1L, "거점", "지역"));
        assertThat(response.destinations()).containsExactly(new TravelFacilitiesResponse.Choice(2L, "농장", "지역"));
    }

    @SuppressWarnings("unchecked")
    private void startable(Optional<Object> activePlan) {
        facility(1L, FacilityType.DISINFECTION_HUB, true, "합성 거점");
        facility(2L, FacilityType.LIVESTOCK_FACILITY, true, "합성 농장");
        StatementSpec vehicle = mock(StatementSpec.class, RETURNS_DEEP_STUBS);
        when(vehicle.param(anyString(), any())).thenReturn(vehicle);
        when(vehicle.query(String.class).optional()).thenReturn(Optional.of("ACTIVE"));
        StatementSpec active = mock(StatementSpec.class, RETURNS_DEEP_STUBS);
        when(active.param(anyString(), any())).thenReturn(active);
        when(active.query(any(RowMapper.class)).optional()).thenReturn(activePlan);
        when(jdbc.sql(contains("SELECT status FROM vehicle"))).thenReturn(vehicle);
        when(jdbc.sql(contains("ended_at IS NULL"))).thenReturn(active);
    }

    private static TravelPlanResponse activePlan(String from, String to) {
        return new TravelPlanResponse(5L, 100L, from, to, null, null, "DRIVING", null, null, to == null ? null : 3L, false, to == null);
    }

    private void assertInvalid(TravelPlanRequest request) {
        assertThatThrownBy(() -> service.start(30L, 100L, request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT));
        verifyNoInteractions(jdbc);
    }

    private Facility facility(long id, FacilityType type, boolean active, String name) {
        Facility facility = mock(Facility.class);
        when(facility.getFacilityId()).thenReturn(id);
        when(facility.getFacilityType()).thenReturn(type);
        when(facility.isActive()).thenReturn(active);
        when(facility.getFacilityName()).thenReturn(name);
        when(facility.getRegion()).thenReturn("지역");
        when(facilities.findById(id)).thenReturn(Optional.of(facility));
        return facility;
    }
}
