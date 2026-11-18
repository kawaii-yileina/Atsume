package com.elaina.search.ai.proxy;
import com.elaina.search.model.entity.user.User;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/**
 * Python AI HTTP 客户端，只负责请求转发和响应透传。
 */
@Component
@RequiredArgsConstructor
public class AiPyClient {

    private final AiPyProperties properties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public ResponseEntity<String> exchange(HttpMethod method, String path, String body,
                                          Long userId, boolean admin) {
        HttpRequest.Builder builder = requestBuilder(method, path, body, userId, admin);
        try {
            HttpResponse<String> response = httpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return ResponseEntity.status(response.statusCode())
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(response.body());
        } catch (IOException e) {
            return ResponseEntity.status(502).body(
                    "{\"code\":502,\"data\":null,\"message\":\"Python AI unavailable\"}");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(502).body(
                    "{\"code\":502,\"data\":null,\"message\":\"Python AI interrupted\"}");
        }
    }

    public ResponseEntity<StreamingResponseBody> stream(HttpMethod method, String path, String body,
                                                        Long userId, boolean admin) {
        HttpRequest.Builder builder = requestBuilder(method, path, body, userId, admin);
        try {
            HttpResponse<InputStream> response = httpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                return ResponseEntity.status(response.statusCode())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .body(output -> output.write(
                                "{\"code\":502,\"data\":null,\"message\":\"Python AI rejected\"}"
                                        .getBytes(StandardCharsets.UTF_8)));
            }
            StreamingResponseBody stream = output -> {
                try (InputStream input = response.body()) {
                    input.transferTo(output);
                    output.flush();
                }
            };
            return ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.TEXT_EVENT_STREAM)
                    .header("Cache-Control", "no-cache")
                    .header("X-Accel-Buffering", "no")
                    .body(stream);
        } catch (IOException e) {
            return ResponseEntity.status(502)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(output -> output.write(
                            "{\"code\":502,\"data\":null,\"message\":\"Python AI unavailable\"}"
                                    .getBytes(StandardCharsets.UTF_8)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(502)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(output -> output.write(
                            "{\"code\":502,\"data\":null,\"message\":\"Python AI interrupted\"}"
                                    .getBytes(StandardCharsets.UTF_8)));
        }
    }

    private HttpRequest.Builder requestBuilder(HttpMethod method, String path, String body,
                                              Long userId, boolean admin) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(
                        properties.getBaseUrl().replaceAll("/+$", "") + path))
                .timeout(Duration.ofSeconds(Math.max(5, properties.getTimeoutSeconds())))
                .header("Content-Type", "application/json")
                .header("X-Internal-Token", properties.getInternalToken())
                .method(method.name(), body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (userId != null && userId > 0) {
            builder.header("X-User-Id", String.valueOf(userId));
        }
        builder.header("X-User-Role", admin ? "admin" : "user");
        return builder;
    }
}
