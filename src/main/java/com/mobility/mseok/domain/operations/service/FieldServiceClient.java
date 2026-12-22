
package com.mobility.mseok.domain.operations.service;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

@Component
public class FieldServiceClient {

    private final RestClient client;

    public FieldServiceClient(@Value("${app.field.base-url:}") String baseUrl,
            @Value("${app.field.service-key:}") String serviceKey) {
        if (baseUrl.isBlank() || serviceKey.isBlank()) {
            client = null;
            return;
        }
        // Uvicorn은 평문 HTTP/2 업그레이드를 지원하지 않아 내부 요청은 HTTP/1.1로 전송한다.
        HttpClient httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(7));
        client = RestClient.builder().baseUrl(baseUrl).defaultHeader("X-Service-Key", serviceKey)
                .requestFactory(factory).build();
    }

    private Map<String, Object> cameras(long facilityId) {
        return exchange("/internal/cameras?facilityId={id}", facilityId, null);
    }

    public List<Map<?, ?>> cameraCatalog(long facilityId) {
        Object data = cameras(facilityId).get("cameras");
        if (!(data instanceof List<?> cameras) || cameras.stream().anyMatch(camera -> !(camera instanceof Map<?, ?>))) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE);
        }
        return cameras.stream().<Map<?, ?>>map(camera -> (Map<?, ?>) camera).toList();
    }

    public String cameraCode(long facilityId, long cameraId) {
        return cameraCatalog(facilityId).stream()
                .filter(camera -> camera.get("cameraId") instanceof Number id && id.longValue() == cameraId)
                .map(camera -> camera.get("cameraCode"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(code -> !code.isBlank())
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    public Map<String, Object> session(long cameraId, long viewerId) {
        return exchange("/internal/cameras/{id}/live-sessions", cameraId,
                Map.of("viewerId", viewerId, "protocol", "MJPEG"));
    }

    public Map<String, Object> predict(long equipmentId, Map<String, Object> request) {
        return exchange("/internal/equipments/{id}/predictions", equipmentId, request);
    }

    public CameraRecognition recognizeCamera(long cameraId) {
        return recognizeCamera(cameraId, null);
    }

    public CameraRecognition recognizeCamera(long cameraId, String triggerId) {
        Map<String, Object> payload = triggerId == null ? Map.of() : Map.of("triggerId", triggerId);
        return exchange("/internal/cameras/{id}/plate-recognitions", cameraId, payload,
                new ParameterizedTypeReference<FieldResponse<CameraRecognition>>() {
                });
    }

    private Map<String, Object> exchange(String uri, long id, Map<String, Object> payload) {
        return exchange(uri, id, payload, new ParameterizedTypeReference<FieldResponse<Map<String, Object>>>() {
        });
    }

    private <T> T exchange(String uri, long id, Map<String, Object> payload,
            ParameterizedTypeReference<FieldResponse<T>> responseType) {
        if (client == null) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE);
        }
        try {
            RestClient.ResponseSpec response = payload == null
                    ? client.get().uri(uri, id).retrieve()
                    : client.post().uri(uri, id).body(payload).retrieve();
            FieldResponse<T> result = response.body(responseType);
            if (result == null || !"SUCCESS".equals(result.code()) || result.data() == null) {
                throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE);
            }
            return result.data();
        } catch (HttpClientErrorException.NotFound exception) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        } catch (RestClientException exception) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE);
        }
    }

    public record CameraRecognition(String status, String plateNumber,
            BigDecimal detectionConfidence, BigDecimal ocrConfidence,
            OffsetDateTime detectedAt, String eventKey) {
    }

    private record FieldResponse<T>(String code, T data) {
    }
}
