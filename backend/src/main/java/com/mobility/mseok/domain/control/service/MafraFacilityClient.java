package com.mobility.mseok.domain.control.service;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.mobility.mseok.domain.control.dto.MafraFacilityRecord;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

/**
 * 농식품 공공데이터 포털의 시설 목록을 받아 전체 페이지가 갖춰졌는지 확인한다.
 */
@Component
public class MafraFacilityClient {

    private static final int PAGE_SIZE = 1000;
    private static final String HUB_DATASET = "Grid_20220621000000000618_1";
    private static final String CHECKPOINT_DATASET = "Grid_20220621000000000619_1";
    private static final ParameterizedTypeReference<Map<String, Page>> RESPONSE = new ParameterizedTypeReference<>() {
    };

    private final RestClient client;
    private final String apiKey;

    public MafraFacilityClient(@Value("${mafra.open-data.base-url}") String baseUrl,
            @Value("${mafra.open-data.api-key}") String apiKey) {
        var requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(6));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.apiKey = apiKey.strip();
    }

    public List<MafraFacilityRecord> fetch(FacilityType type) {
        if (apiKey.isBlank()) {
            throw new BusinessException(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE,
                    "농식품 공공데이터 API 인증키를 설정해 주세요.");
        }
        String dataset = switch (type) {
            case DISINFECTION_HUB -> HUB_DATASET;
            case CHECKPOINT -> CHECKPOINT_DATASET;
            case LIVESTOCK_FACILITY -> throw new BusinessException(ErrorCode.INVALID_INPUT);
        };
        Page first = fetchPage(dataset, 1);
        int total = first.totalCnt();
        Map<String, MafraFacilityRecord> rows = new LinkedHashMap<>();
        addPage(rows, first, total, 1);
        for (int start = PAGE_SIZE + 1; start <= total; start += PAGE_SIZE) {
            addPage(rows, fetchPage(dataset, start), total, start);
        }
        return List.copyOf(rows.values());
    }

    private Page fetchPage(String dataset, int start) {
        Map<String, Page> envelope;
        try {
            envelope = client.get()
                    .uri(builder -> builder.pathSegment("openapi", apiKey, "json", dataset,
                            Integer.toString(start), Long.toString((long) start + PAGE_SIZE - 1)).build())
                    .retrieve()
                    .body(RESPONSE);
        } catch (RestClientException exception) {
            // 요청 URL 경로에 인증키가 있으므로 상위 계층에는 안전한 오류만 전달한다.
            throw new BusinessException(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE);
        }
        Page page = envelope == null ? null : envelope.get(dataset);
        if (page != null && page.result() != null && "INFO-100".equals(page.result().code())) {
            throw new BusinessException(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE,
                    "농식품 공공데이터 API 키와 이용 권한을 확인해 주세요.");
        }
        if (page == null || page.result() == null || !"INFO-000".equals(page.result().code())) {
            throw new BusinessException(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE);
        }
        return page;
    }

    private void addPage(Map<String, MafraFacilityRecord> rows, Page page, int total, int start) {
        // 빈 응답이나 조회 도중 개수가 바뀐 응답으로 기존 목록을 교체하지 않는다.
        if (total < 1 || page.totalCnt() != total || page.startRow() != start || page.row() == null
                || page.row().size() != Math.min(PAGE_SIZE, total - start + 1)) {
            throw new BusinessException(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE);
        }
        for (SourceRow row : page.row()) {
            String name = clean(row.name());
            String address = clean(row.address());
            if (name == null || address == null || name.length() > 100 || address.length() > 255) {
                throw new BusinessException(ErrorCode.PUBLIC_FACILITY_DATA_UNAVAILABLE);
            }
            BigDecimal latitude = coordinate(row.latitude(), 90);
            BigDecimal longitude = coordinate(row.longitude(), 180);
            if (latitude == null || longitude == null) {
                latitude = null;
                longitude = null;
            }
            MafraFacilityRecord facility = new MafraFacilityRecord(name, address, regionOf(address), latitude,
                    longitude,
                    clean(row.operatingHours()), clean(row.publicContactPhone()));
            rows.merge(facility.sourceKey(), facility, (previous, current) -> previous.latitude() == null
                    ? current
                    : previous);
        }
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip().replaceAll("\\s+", " ");
    }

    private static String regionOf(String address) {
        String[] parts = address.split(" ", 3);
        // 원본 주소는 보존하면서 같은 행정구역의 옛 표기까지 현재 시도 필터에 포함한다.
        String province = switch (parts[0]) {
            case "전라북도" -> "전북특별자치도";
            case "강원도" -> "강원특별자치도";
            default -> parts[0];
        };
        return parts.length == 1 ? province : province + " " + parts[1];
    }

    private static BigDecimal coordinate(String value, int limit) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            BigDecimal coordinate = new BigDecimal(value.strip());
            return coordinate.signum() != 0 && coordinate.abs().compareTo(BigDecimal.valueOf(limit)) <= 0
                    ? coordinate
                    : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Page(int totalCnt, int startRow, Result result, List<SourceRow> row) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Result(String code) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SourceRow(
            @JsonAlias( {
                    "PSTN_DSNF_PLC_NM", "GURPOST_NM"}) String name,
            @JsonAlias({"ADDR", "ADRES"}) String address,
            @JsonProperty("LAT") String latitude,
            @JsonProperty("LOT") String longitude,
            @JsonProperty("OPER_HR") String operatingHours,
            @JsonProperty("PIC_TELNO") String publicContactPhone){
    }
}
