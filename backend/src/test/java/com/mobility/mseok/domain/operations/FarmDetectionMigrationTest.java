package com.mobility.mseok.domain.operations;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class FarmDetectionMigrationTest {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7-alpine");

    @Test
    void upgradesVersion17WithoutDeletingLegacyRecords() {
        DriverManagerDataSource source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword());
        Flyway.configure().dataSource(source).target("17").load().migrate();
        JdbcClient jdbc = JdbcClient.create(source);
        long driver = jdbc
                .sql("INSERT INTO user_account (user_name, role) VALUES ('test driver', 'DRIVER') RETURNING user_id")
                .query(Long.class).single();
        long hub = jdbc.sql("""
                INSERT INTO facility (facility_name, facility_type)
                VALUES ('test hub', 'DISINFECTION_HUB') RETURNING facility_id
                """).query(Long.class).single();
        long farm = jdbc.sql("""
                INSERT INTO facility (facility_name, facility_type, facility_subtype)
                VALUES ('test farm', 'LIVESTOCK_FACILITY', 'FARM') RETURNING facility_id
                """).query(Long.class).single();
        long vehicle = jdbc.sql("""
                INSERT INTO vehicle (owner_user_id, plate_no, vehicle_type)
                VALUES (:driver, '99하0000', 'VT01') RETURNING vehicle_id
                """).param("driver", driver).query(Long.class).single();
        long policy = jdbc.sql("""
                INSERT INTO judgment_policy (disinfect_valid_hours, redisinfect_window_hours, min_confidence,
                    duplicate_window_sec, effective_from, created_by)
                VALUES (24, 72, 0.8, 10, now() - interval '1 day', :driver) RETURNING policy_id
                """).param("driver", driver).query(Long.class).single();
        long farmEntry = legacyEntry(jdbc, farm, vehicle, policy, "NO_RECORD", "ENTERED");
        long hubEntry = legacyEntry(jdbc, hub, vehicle, policy, "NO_RECORD", "ENTERED");
        long expiredEntry = legacyEntry(jdbc, farm, vehicle, policy, "EXPIRED", "ENTERED");
        long waitingEntry = legacyEntry(jdbc, farm, vehicle, policy, "NO_RECORD", "WAITING");
        long notification = jdbc
                .sql("""
                        INSERT INTO notification (facility_id, category, severity, title, message,
                            target_type, target_id, created_at)
                        VALUES (:hub, 'VIOLATION', 'WARNING', 'legacy', 'legacy', 'VIOLATION', :entry, now())
                        RETURNING notification_id
                        """)
                .param("hub", hub).param("entry", hubEntry).query(Long.class).single();
        jdbc.sql("INSERT INTO notification_read (notification_id, user_id, read_at) VALUES (:id, :driver, now())")
                .param("id", notification).param("driver", driver).update();
        jdbc.sql("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, route_to, started_at)
                VALUES (:vehicle, :driver, 'old origin', 'old destination', now())
                """).param("vehicle", vehicle).param("driver", driver).update();
        jdbc.sql("""
                INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, source)
                VALUES (:vehicle, 35, 128, now(), now(), 'DEVICE')
                """).param("vehicle", vehicle).update();

        Flyway.configure().dataSource(source).target("18").load().migrate();
        assertThat(jdbc.sql("SELECT checksum FROM flyway_schema_history WHERE version = '18'")
                .query(Integer.class).single()).isEqualTo(1612701056);
        Flyway.configure().dataSource(source).target("20").load().migrate();
        jdbc.sql("""
                UPDATE plate_recognition SET confidence = 0.65, detection_confidence = 0.65, ocr_confidence = 0.98
                WHERE recognition_id = (SELECT recognition_id FROM vehicle_entry WHERE entry_id = :entry)
                """).param("entry", hubEntry).update();
        Flyway.configure().dataSource(source).target("22").load().migrate();
        long legacyCert = jdbc.sql("""
                INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at)
                VALUES (:vehicle, '99하0000', :hub, now(), now() + interval '1 day', 'LEGACY-V22-CERT', now())
                RETURNING disinfection_id
                """).param("vehicle", vehicle).param("hub", hub).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO visit_disinfection_draft (entry_id, driver_name, driver_phone, vehicle_type,
                    route_from, route_to, disinfection_note, issued_disinfection_id, completion_key)
                VALUES (:entry, 'legacy driver', '01012345678', 'VT01', 'legacy origin', 'test farm',
                    'legacy note', :cert, 'legacy-key')
                """).param("entry", hubEntry).param("cert", legacyCert).update();
        Flyway.configure().dataSource(source).load().migrate();
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '19'")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '20'")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '21'")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '23'")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '24'")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT success FROM flyway_schema_history WHERE version = '25'")
                .query(Boolean.class).single()).isTrue();
        long customCert = jdbc.sql("""
                INSERT INTO disinfection (plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at, driver_name, driver_phone, vehicle_type)
                VALUES ('88허0001', :hub, now() + interval '1 minute', now() + interval '1 day',
                    'CUSTOM-V25-CERT', now(), '합성 운전자', '010-0000-0000', '개인 화물')
                RETURNING disinfection_id
                """).param("hub", hub).query(Long.class).single();
        assertThat(jdbc.sql("SELECT vehicle_type FROM disinfection WHERE disinfection_id = :id")
                .param("id", customCert).query(String.class).single()).isEqualTo("개인 화물");
        assertThat(jdbc.sql("SELECT count(*) FROM judgment_policy WHERE effective_to IS NULL")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM information_schema.tables
                WHERE table_name = 'visit_disinfection_draft'
                """).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT entry_id, completion_key, driver_name, driver_phone, vehicle_type,
                    route_from, destination_facility_id, disinfection_note
                FROM disinfection WHERE disinfection_id = :id
                """).param("id", legacyCert).query().singleRow())
                .containsEntry("entry_id", hubEntry)
                .containsEntry("completion_key", "legacy-key")
                .containsEntry("driver_name", "legacy driver")
                .containsEntry("driver_phone", "01012345678")
                .containsEntry("vehicle_type", "VT01")
                .containsEntry("route_from", "legacy origin")
                .containsEntry("destination_facility_id", farm)
                .containsEntry("disinfection_note", "legacy note");
        assertThat(jdbc.sql("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_name = 'plate_recognition' AND column_name = 'confidence'
                """).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("""
                SELECT count(*) FROM judgment_policy
                WHERE policy_id = :policy AND min_detection_confidence = 0.5 AND min_ocr_confidence = 0.8
                """).param("policy", policy).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM plate_recognition
                WHERE detection_confidence = 0.65 AND ocr_confidence = 0.98 AND result = 'SUCCESS'
                """).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("""
                SELECT count(*) FROM plate_recognition
                WHERE detection_confidence IS NULL AND ocr_confidence IS NULL
                """).query(Long.class).single()).isEqualTo(3);

        assertThat(jdbc.sql("SELECT count(*) FROM vehicle_entry").query(Long.class).single()).isEqualTo(4);
        assertThat(jdbc.sql("SELECT violation_type FROM vehicle_entry WHERE entry_id = :id")
                .param("id", farmEntry).query(String.class).single()).isEqualTo("NO_RECORD");
        assertThat(jdbc.sql("""
                SELECT count(*) FROM vehicle_entry WHERE entry_id IN (:hub, :expired, :waiting)
                    AND violation_type IS NULL AND review_status = 'PENDING'
                """).param("hub", hubEntry).param("expired", expiredEntry).param("waiting", waitingEntry)
                .query(Long.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT audience FROM notification WHERE notification_id = :id").param("id", notification)
                .query(String.class).single()).isEqualTo("HIDDEN");
        assertThat(jdbc.sql("SELECT count(*) FROM notification_read").query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT route_from FROM driver_travel_plan").query(String.class).single())
                .isEqualTo("old origin");
        assertThat(jdbc.sql("SELECT trip_scoped FROM gps_track").query(Boolean.class).single()).isFalse();
    }

    @Test
    void seedsDefaultJudgmentPolicyOnEmptyDatabase() {
        DriverManagerDataSource source = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword());
        JdbcClient adminJdbc = JdbcClient.create(source);
        adminJdbc.sql("DROP SCHEMA IF EXISTS fresh_v24 CASCADE").update();
        adminJdbc.sql("CREATE SCHEMA fresh_v24").update();
        Flyway.configure().dataSource(source).schemas("fresh_v24").defaultSchema("fresh_v24").load().migrate();

        assertThat(adminJdbc.sql("""
                SELECT disinfect_valid_hours, redisinfect_window_hours, min_detection_confidence,
                    min_ocr_confidence, duplicate_window_sec, effective_to, created_by
                FROM fresh_v24.judgment_policy
                """).query().singleRow())
                .containsEntry("disinfect_valid_hours", 24)
                .containsEntry("redisinfect_window_hours", 72)
                .containsEntry("duplicate_window_sec", 10)
                .containsEntry("effective_to", null)
                .containsEntry("created_by", null);
        assertThat(adminJdbc.sql("""
                SELECT count(*) FROM fresh_v24.judgment_policy
                WHERE effective_from <= now() AND effective_to IS NULL
                    AND min_detection_confidence = 0.50 AND min_ocr_confidence = 0.80
                """).query(Long.class).single()).isEqualTo(1);
    }

    private long legacyEntry(JdbcClient jdbc, long facility, long vehicle, long policy, String reason, String result) {
        long recognition = jdbc.sql("""
                INSERT INTO plate_recognition (facility_id, recognized_at, recognized_plate, result)
                VALUES (:facility, now(), '99하0000', 'SUCCESS') RETURNING recognition_id
                """).param("facility", facility).query(Long.class).single();
        return jdbc.sql("""
                INSERT INTO vehicle_entry (recognition_id, facility_id, vehicle_id, plate_no, attempted_at, judgment,
                    judgment_reason, judged_at, policy_id, entry_result, entry_result_at, review_status)
                VALUES (:recognition, :facility, :vehicle, '99하0000', now(), 'UNFULFILLED', :reason, now(), :policy,
                    :result, CASE WHEN :result = 'ENTERED' THEN now() END, 'PENDING') RETURNING entry_id
                """).param("recognition", recognition).param("facility", facility).param("vehicle", vehicle)
                .param("reason", reason).param("policy", policy).param("result", result).query(Long.class).single();
    }
}
