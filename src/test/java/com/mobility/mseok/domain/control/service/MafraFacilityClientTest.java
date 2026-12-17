package com.mobility.mseok.domain.control.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.mobility.mseok.domain.control.dto.MafraFacilityRecord;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;

class MafraFacilityClientTest {

    private static final String DATASET = "Grid_20220621000000000619_1";
    private static final String PLACE = """
            {"GURPOST_NM":"합성 통제초소 A","ADRES":"전라북도 전주시 합성로 1","LAT":35.81,"LOT":127.13}
            """;

    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void fetchesAllPagesAndKeepsOneRowPerFacility() {
        respond(1, 1000, page(1001, 1, String.join(",", Collections.nCopies(1000, PLACE))));
        respond(1001, 2000, page(1001, 1001, PLACE.replace("초소 A", "초소 B")));

        var records = client().fetch(FacilityType.CHECKPOINT);

        assertThat(records).extracting(MafraFacilityRecord::name).containsExactly("합성 통제초소 A", "합성 통제초소 B");
        assertThat(records.getFirst().latitude()).isEqualByComparingTo("35.81");
        assertThat(records.getFirst().region()).isEqualTo("전북특별자치도 전주시");
    }

    @Test
    void rejectsAnIncompleteSnapshot() {
        respond(1, 1000, page(2, 1, PLACE));

        assertThatThrownBy(() -> client().fetch(FacilityType.CHECKPOINT))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE));
    }

    private MafraFacilityClient client() {
        return new MafraFacilityClient("http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
    }

    private String page(int total, int start, String rows) {
        return """
                {"%s":{"totalCnt":%d,"startRow":%d,"result":{"code":"INFO-000"},"row":[%s]}}
                """.formatted(DATASET, total, start, rows);
    }

    private void respond(int start, int end, String body) {
        server.createContext("/openapi/test-key/json/" + DATASET + "/" + start + "/" + end, exchange -> {
            try (exchange) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
    }
}
