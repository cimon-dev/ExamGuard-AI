package com.examguard.modules.health;

import com.examguard.config.AiServiceProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AiServiceClientTest {

    @Test
    void checkReadinessSendsServiceKeyAndParsesResponse() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai-service:8000");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("http://ai-service:8000/internal/v1/status"))
                .andExpect(header("X-Service-Key", "secret-123"))
                .andExpect(header("X-Correlation-Id", "health-check"))
                .andRespond(withSuccess("{\"ready\":true,\"modelName\":\"buffalo_s\"}", MediaType.APPLICATION_JSON));

        AiServiceClient client = new AiServiceClient(
                builder.build(),
                new AiServiceProperties("http://ai-service:8000", "secret-123", 1000, 2000)
        );

        AiServiceClient.AiHealthStatus status = client.checkReadiness();
        assertThat(status.status()).isEqualTo("UP");
        assertThat(status.ready()).isTrue();
        assertThat(status.modelName()).isEqualTo("buffalo_s");
        server.verify();
    }

    @Test
    void checkReadinessReturnsUnavailableOnAiFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ai-service:8000");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo("http://ai-service:8000/internal/v1/status"))
                .andRespond(withServerError());

        AiServiceClient client = new AiServiceClient(
                builder.build(),
                new AiServiceProperties("http://ai-service:8000", "secret-123", 1000, 2000)
        );

        AiServiceClient.AiHealthStatus status = client.checkReadiness();
        assertThat(status.status()).isEqualTo("UNAVAILABLE");
        assertThat(status.ready()).isFalse();
        server.verify();
    }
}
