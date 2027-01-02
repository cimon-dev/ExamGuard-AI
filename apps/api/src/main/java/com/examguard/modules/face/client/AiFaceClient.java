package com.examguard.modules.face.client;

import com.examguard.common.web.TraceIdFilter;
import com.examguard.config.AiServiceProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * Internal HTTP client for Backend -> FastAPI AI Service.
 * NEVER logs base64 images or embedding arrays (AGENTS.md §4).
 */
@Component
public class AiFaceClient {

    private static final Logger log = LoggerFactory.getLogger(AiFaceClient.class);

    private final RestClient restClient;
    private final AiServiceProperties properties;

    public AiFaceClient(
            @Qualifier("aiRestClient") RestClient restClient,
            AiServiceProperties properties
    ) {
        this.restClient = restClient;
        this.properties = properties;
    }

    public AiEnrollExtractResponse enrollExtract(String imageBase64) {
        String traceId = currentTraceId();
        try {
            AiEnrollExtractResponse response = restClient.post()
                    .uri("/internal/v1/face/enroll-extract")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Service-Key", properties.internalSecret())
                    .header("X-Correlation-Id", traceId)
                    .body(Map.of("imageBase64", imageBase64))
                    .retrieve()
                    .body(AiEnrollExtractResponse.class);
            if (response == null) {
                throw new AiServiceUnavailableException("Empty response from AI enroll-extract", 502, "AI_EMPTY_RESPONSE");
            }
            return response;
        } catch (AiServiceUnavailableException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            log.warn("AI enroll-extract HTTP error [traceId={}, httpStatus={}]", traceId, code);
            if (code == 413) {
                throw new AiPayloadTooLargeException("AI service rejected oversized image payload");
            }
            throw new AiServiceUnavailableException("AI enroll-extract failed with HTTP " + code, code, "AI_HTTP_" + code);
        } catch (Exception ex) {
            log.warn("AI enroll-extract transport failure [traceId={}, errorType={}]", traceId, ex.getClass().getSimpleName());
            throw new AiServiceUnavailableException("AI service unreachable or timed out", 503, "AI_TIMEOUT_OR_NETWORK");
        }
    }

    public AiVerifyLivenessResponse verifyLiveness(String challengeType, List<String> framesBase64) {
        String traceId = currentTraceId();
        try {
            AiVerifyLivenessResponse response = restClient.post()
                    .uri("/internal/v1/face/verify-liveness")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Service-Key", properties.internalSecret())
                    .header("X-Correlation-Id", traceId)
                    .body(Map.of(
                            "challengeType", challengeType,
                            "framesBase64", framesBase64
                    ))
                    .retrieve()
                    .body(AiVerifyLivenessResponse.class);
            if (response == null) {
                throw new AiServiceUnavailableException("Empty response from AI verify-liveness", 502, "AI_EMPTY_RESPONSE");
            }
            return response;
        } catch (AiServiceUnavailableException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            log.warn("AI verify-liveness HTTP error [traceId={}, httpStatus={}]", traceId, code);
            if (code == 413) {
                throw new AiPayloadTooLargeException("AI service rejected oversized frames payload");
            }
            throw new AiServiceUnavailableException("AI verify-liveness failed with HTTP " + code, code, "AI_HTTP_" + code);
        } catch (Exception ex) {
            log.warn("AI verify-liveness transport failure [traceId={}, errorType={}]", traceId, ex.getClass().getSimpleName());
            throw new AiServiceUnavailableException("AI service unreachable or timed out", 503, "AI_TIMEOUT_OR_NETWORK");
        }
    }

    public AiAnalyzeFrameResponse analyzeFrame(String imageBase64) {
        String traceId = currentTraceId();
        try {
            AiAnalyzeFrameResponse response = restClient.post()
                    .uri("/internal/v1/proctoring/analyze-frame")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Service-Key", properties.internalSecret())
                    .header("X-Correlation-Id", traceId)
                    .body(Map.of("imageBase64", imageBase64))
                    .retrieve()
                    .body(AiAnalyzeFrameResponse.class);
            if (response == null) {
                throw new AiServiceUnavailableException("Empty response from AI analyze-frame", 502, "AI_EMPTY_RESPONSE");
            }
            return response;
        } catch (AiServiceUnavailableException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            log.warn("AI analyze-frame HTTP error [traceId={}, httpStatus={}]", traceId, code);
            if (code == 413) {
                throw new AiPayloadTooLargeException("AI service rejected oversized frame payload");
            }
            throw new AiServiceUnavailableException("AI analyze-frame failed with HTTP " + code, code, "AI_HTTP_" + code);
        } catch (Exception ex) {
            log.warn("AI analyze-frame transport failure [traceId={}, errorType={}]", traceId, ex.getClass().getSimpleName());
            throw new AiServiceUnavailableException("AI service unreachable or timed out", 503, "AI_TIMEOUT_OR_NETWORK");
        }
    }

    private String currentTraceId() {
        String t = MDC.get(TraceIdFilter.MDC_KEY);
        return (t != null && !t.isBlank()) ? t : "ai-call";
    }

    public record AiQualityMetrics(
            double blur,
            double brightness,
            double faceSizeRatio,
            boolean passed,
            String reasonCode
    ) {}

    public record AiEnrollExtractResponse(
            String requestId,
            String task,
            String status,
            int faceCount,
            AiQualityMetrics quality,
            float[] embedding,
            String modelName,
            String modelVersion,
            int latencyMs
    ) {}

    public record AiVerifyLivenessResponse(
            String requestId,
            String task,
            String status,
            boolean livenessPassed,
            double livenessScore,
            int faceCount,
            AiQualityMetrics quality,
            float[] embedding,
            String modelName,
            String modelVersion,
            int latencyMs
    ) {
        /** Frames nobody can read are judged like a picture that is too poor. */
        public static AiVerifyLivenessResponse unreadable(int latencyMs) {
            return new AiVerifyLivenessResponse(null, "VERIFY_LIVENESS", "LOW_QUALITY", false, 0, 0, null, null, null, null, latencyMs);
        }
    }

    public record AiHeadPose(
            double yaw,
            boolean lookingAway
    ) {}

    public record AiAnalyzeFrameResponse(
            String requestId,
            String task,
            String status,
            int faceCount,
            AiQualityMetrics quality,
            AiHeadPose headPose,
            List<String> flags,
            float[] embedding,
            String modelName,
            String modelVersion,
            int latencyMs
    ) {}

    public static class AiServiceUnavailableException extends RuntimeException {
        private final int httpStatus;
        private final String errorCode;

        public AiServiceUnavailableException(String message, int httpStatus, String errorCode) {
            super(message);
            this.httpStatus = httpStatus;
            this.errorCode = errorCode;
        }

        public int getHttpStatus() { return httpStatus; }

        /** The service works, but what it was sent is not a picture. */
        public boolean isUnreadableImage() { return httpStatus == 400 || httpStatus == 422; }
        public String getErrorCode() { return errorCode; }
    }

    public static class AiPayloadTooLargeException extends RuntimeException {
        public AiPayloadTooLargeException(String message) {
            super(message);
        }
    }
}
