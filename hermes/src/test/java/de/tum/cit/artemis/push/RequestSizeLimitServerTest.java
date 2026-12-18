package de.tum.cit.artemis.push;

import de.tum.cit.artemis.push.apns.ApnsSendService;
import de.tum.cit.artemis.push.firebase.FirebaseSendService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Runs against a real servlet container, because a body without a declared length (chunked transfer encoding) cannot
 * be produced through MockMvc.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestSizeLimitServerTest {

    private static final int LIMIT_BYTES = 4 * 1024 * 1024;

    @LocalServerPort
    private int port;

    @MockitoBean
    private ApnsSendService apnsSendService;

    @MockitoBean
    private FirebaseSendService firebaseSendService;

    @MockitoBean
    private BuildProperties buildProperties;

    @Test
    void chunkedBodyAboveTheLimitIsAnsweredWith413() throws Exception {
        // Just above the limit, so that only a sliver of the body is left unread when the server stops reading.
        String prefix = "{\"initializationVector\":\"iv\",\"token\":\"t\",\"payloadCipherText\":\"";
        byte[] body = (prefix + "a".repeat(LIMIT_BYTES) + "\"}").getBytes();

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/push_notification/send_apns"))
                .header("Content-Type", "application/json")
                // No declared length: the client uses chunked transfer encoding.
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                .build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        // (The mock also receives the application-ready event, so only the send itself is checked.)
        verify(apnsSendService, never()).send(any());
    }
}
