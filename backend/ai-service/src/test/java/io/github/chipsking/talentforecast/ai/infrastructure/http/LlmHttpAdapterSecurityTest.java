package io.github.chipsking.talentforecast.ai.infrastructure.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.chipsking.talentforecast.ai.domain.ApiException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmHttpAdapterSecurityTest {

    private static HttpServer server;
    private static final AtomicReference<String> LAST_AUTH_HEADER = new AtomicReference<>();

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            LAST_AUTH_HEADER.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            byte[] body = new ObjectMapper().writeValueAsBytes(Map.of(
                    "choices", List.of(Map.of("message", Map.of("role", "assistant", "content", "{\"skills\":[]}")))
            ));
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void p1ShouldBindDefaultApiKeyToDefaultBaseUrlOriginAndNeverExfiltrateToOtherEndpoint() {
        ObjectMapper objectMapper = new ObjectMapper();
        int port = server.getAddress().getPort();
        String serverUrl = "http://127.0.0.1:" + port;

        // 1. Same-origin endpoint uses server defaultApiKey when no overrideApiKey is present
        LlmHttpAdapter sameOriginAdapter = new LlmHttpAdapter(
                objectMapper, 1000, 2000, serverUrl, "sk-deploy-default-secret"
        );
        LAST_AUTH_HEADER.set(null);
        sameOriginAdapter.invokeChatCompletion(
                "qwen-local", "{\"endpoint\":\"" + serverUrl + "\"}", null, "sys", "{}"
        );
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("Bearer sk-deploy-default-secret");

        // 2. Different-origin endpoint MUST NOT receive server defaultApiKey
        LlmHttpAdapter otherOriginAdapter = new LlmHttpAdapter(
                objectMapper, 1000, 2000, "http://127.0.0.1:11434", "sk-deploy-default-secret"
        );
        LAST_AUTH_HEADER.set("SHOULD_BE_CLEARED");
        otherOriginAdapter.invokeChatCompletion(
                "qwen-remote", "{\"endpoint\":\"" + serverUrl + "\"}", null, "sys", "{}"
        );
        assertThat(LAST_AUTH_HEADER.get()).isNull();

        // 3. Explicit decrypted per-row overrideApiKey is sent cleanly to target endpoint
        otherOriginAdapter.invokeChatCompletion(
                "qwen-remote", "{\"endpoint\":\"" + serverUrl + "\"}", "sk-row-encrypted-key", "sys", "{}"
        );
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("Bearer sk-row-encrypted-key");
    }

    @Test
    void p1ShouldNeverReadEnvironmentVariablesFromLegacyApiKeyEnvConfigRef() {
        ObjectMapper objectMapper = new ObjectMapper();
        String serverUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        LlmHttpAdapter adapter = new LlmHttpAdapter(
                objectMapper, 1000, 2000, "http://127.0.0.1:11434", ""
        );

        LAST_AUTH_HEADER.set("SHOULD_BE_CLEARED");
        adapter.invokeChatCompletion(
                "qwen-legacy",
                "{\"endpoint\":\"" + serverUrl + "\",\"apiKeyEnv\":\"PATH\"}",
                null,
                "sys",
                "{}"
        );
        assertThat(LAST_AUTH_HEADER.get()).isNull();
    }

    @Test
    void p2ShouldRejectEmbeddedCredentialsInRuntimeEndpoint() {
        ObjectMapper objectMapper = new ObjectMapper();
        int port = server.getAddress().getPort();
        LlmHttpAdapter adapter = new LlmHttpAdapter(
                objectMapper, 1000, 2000, "http://127.0.0.1:11434", ""
        );

        LAST_AUTH_HEADER.set("NOT_CALLED");
        assertThatThrownBy(() -> adapter.invokeChatCompletion(
                "qwen-dirty",
                "{\"endpoint\":\"http://user:pass@127.0.0.1:" + port + "\"}",
                null,
                "sys",
                "{}"
        )).isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(apiEx.getErrorCode()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");
                });
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("NOT_CALLED");

        assertThatThrownBy(() -> adapter.invokeChatCompletion(
                "qwen-dirty-query",
                "{\"endpoint\":\"http://127.0.0.1:" + port + "?key=secret\"}",
                null,
                "sys",
                "{}"
        )).isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException apiEx = (ApiException) ex;
                    assertThat(apiEx.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(apiEx.getErrorCode()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");
                });
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("NOT_CALLED");
    }
}
