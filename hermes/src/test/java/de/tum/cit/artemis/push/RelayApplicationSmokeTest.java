package de.tum.cit.artemis.push;

import de.tum.cit.artemis.push.apns.ApnsSendService;
import de.tum.cit.artemis.push.common.NotificationRequest;
import de.tum.cit.artemis.push.common.PushNotificationApiType;
import de.tum.cit.artemis.push.firebase.FirebaseSendService;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.multipart.MultipartResolver;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.request.async.DeferredResult;

import java.io.BufferedReader;
import java.io.UnsupportedEncodingException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-context smoke test: boots the whole Spring Boot application and drives every HTTP endpoint
 * through MockMvc. The two gateway services and {@link BuildProperties} are replaced with mocks so
 * this test verifies wiring, request/response mapping and health aggregation without needing real
 * credentials. The gateway-level behaviour itself is covered by the dedicated service tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RelayApplicationSmokeTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext applicationContext;

    @MockitoBean
    private ApnsSendService apnsSendService;

    @MockitoBean
    private FirebaseSendService firebaseSendService;

    @MockitoBean
    private BuildProperties buildProperties;

    @BeforeEach
    void setUp() {
        when(buildProperties.getVersion()).thenReturn("9.9.9-test");
    }

    @Test
    void healthEndpointAggregatesServiceHealthAndVersion() throws Exception {
        when(apnsSendService.isHealthy()).thenReturn(true);
        when(firebaseSendService.isHealthy()).thenReturn(false);

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isApnsConnected").value(true))
                .andExpect(jsonPath("$.isFirebaseConnected").value(false))
                .andExpect(jsonPath("$.versionNumber").value("9.9.9-test"));
    }

    @Test
    void aliveEndpointReturnsOk() throws Exception {
        mockMvc.perform(get("/api/push_notification/alive"))
                .andExpect(status().isOk());
    }

    @Test
    void sendApnsDeserializesRequestAndDelegatesToApnsService() throws Exception {
        when(apnsSendService.send(any())).thenReturn(deferred(HttpStatus.OK));
        String body = """
                {"initializationVector":"iv","payloadCipherText":"cipher","token":"token-1","apiType":"IOS_V2"}""";

        // The endpoint returns a DeferredResult, so the response is produced via an async dispatch.
        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(apnsSendService).send(captor.capture());
        assertThat(captor.getValue().token()).isEqualTo("token-1");
        assertThat(captor.getValue().apiType()).isEqualTo(PushNotificationApiType.IOS_V2);
        assertThat(captor.getValue().initializationVector()).isEqualTo("iv");
        assertThat(captor.getValue().payloadCipherText()).isEqualTo("cipher");
    }

    @Test
    void sendApnsPropagatesServiceErrorStatus() throws Exception {
        when(apnsSendService.send(any())).thenReturn(deferred(HttpStatus.EXPECTATION_FAILED));
        String body = """
                {"initializationVector":"iv","payloadCipherText":"cipher","token":"token","apiType":"DEFAULT"}""";

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isExpectationFailed());
    }

    @Test
    void sendFirebaseDeserializesBatchAndDelegatesToFirebaseService() throws Exception {
        when(firebaseSendService.send(anyList())).thenReturn(deferred(HttpStatus.OK));
        String body = """
                {"notificationRequest":[
                  {"initializationVector":"iv1","payloadCipherText":"c1","token":"t1","apiType":"DEFAULT"},
                  {"initializationVector":"iv2","payloadCipherText":"c2","token":"t2","apiType":"IOS_V2"}
                ]}""";

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationRequest>> captor = ArgumentCaptor.forClass(List.class);
        verify(firebaseSendService).send(captor.capture());
        assertThat(captor.getValue()).hasSize(2);
        assertThat(captor.getValue().get(0).token()).isEqualTo("t1");
        assertThat(captor.getValue().get(1).apiType()).isEqualTo(PushNotificationApiType.IOS_V2);
    }

    @Test
    void sendApnsRejectsEmptyFieldsWithBadRequest() throws Exception {
        String body = """
                {"initializationVector":"iv","payloadCipherText":"cipher","token":"","apiType":"IOS_V2"}""";

        mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(apnsSendService);
    }

    @Test
    void sendApnsRejectsMissingFieldsWithBadRequest() throws Exception {
        mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(apnsSendService);
    }

    // One malformed entry (e.g. a token a user registered with Artemis, which does not validate it) must not stop the
    // other recipients of the same batch from being notified; previously FCM failed only that one message.
    @Test
    void sendFirebaseDropsInvalidEntriesAndStillRelaysTheValidOnes() throws Exception {
        when(firebaseSendService.send(anyList())).thenReturn(deferred(HttpStatus.OK));
        String body = """
                {"notificationRequest":[
                  {"initializationVector":"iv1","payloadCipherText":"c1","token":"good1"},
                  {"initializationVector":"iv2","payloadCipherText":"c2","token":""},
                  {"initializationVector":"iv3","payloadCipherText":"c3","token":"bad token/with?chars"},
                  {"initializationVector":"iv4","payloadCipherText":"c4","token":"%s"},
                  {"initializationVector":"iv5","payloadCipherText":"%s","token":"oversizedPayload"},
                  {"initializationVector":"%s","payloadCipherText":"c6","token":"oversizedIv"},
                  {"payloadCipherText":"c7","token":"missingIv"},
                  null,
                  {"initializationVector":"iv8","payloadCipherText":"c8","token":"good2"}
                ]}""".formatted("a".repeat(513), "a".repeat(4097), "a".repeat(129));

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NotificationRequest>> captor = ArgumentCaptor.forClass(List.class);
        verify(firebaseSendService).send(captor.capture());
        assertThat(captor.getValue()).extracting(NotificationRequest::token).containsExactly("good1", "good2");
    }

    @Test
    void sendFirebaseRejectsABatchWithoutAnyValidEntryWithBadRequest() throws Exception {
        String body = """
                {"notificationRequest":[
                  {"initializationVector":"iv1","payloadCipherText":"c1","token":""},
                  {"initializationVector":"iv2","payloadCipherText":"c2","token":"bad token"}
                ]}""";

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(firebaseSendService);
    }

    @Test
    void sendFirebaseAcceptsAnEmptyBatch() throws Exception {
        when(firebaseSendService.send(anyList())).thenReturn(deferred(HttpStatus.OK));

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notificationRequest\":[]}"))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());
    }

    // The relay is unauthenticated: whatever a caller sends and we reject must not be copied into our logs (device
    // tokens are sensitive, and a payload of several MB would turn every rejected request into a log flood).
    @Test
    void rejectedRequestsAreLoggedWithoutTheRejectedValues() throws Exception {
        String secretToken = "secret-token/rejected";
        String hugePayload = "P".repeat(100_000);
        ch.qos.logback.classic.Logger rootLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender = new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        rootLogger.addAppender(appender);
        try {
            mockMvc.perform(post("/api/push_notification/send_apns")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(apnsBody("iv", hugePayload, secretToken)))
                    .andExpect(status().isBadRequest());
        }
        finally {
            rootLogger.detachAppender(appender);
        }

        List<String> messages = appender.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).anyMatch(message -> message.contains("payloadCipherText") && message.contains("token"));
        assertThat(messages).noneMatch(message -> message.contains(secretToken) || message.contains("PPPPPPPPPP"));
        assertThat(messages).allMatch(message -> message.length() < 1_000);
    }

    @Test
    void sendFirebaseRejectsMissingBatchWithBadRequest() throws Exception {
        mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(firebaseSendService);
    }

    @Test
    void sendFirebaseAcceptsEntriesWithoutApiType() throws Exception {
        // Android requests carry no apiType; it must stay optional.
        when(firebaseSendService.send(anyList())).thenReturn(deferred(HttpStatus.OK));
        String body = """
                {"notificationRequest":[{"initializationVector":"iv1","payloadCipherText":"c1","token":"t1"}]}""";

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());
    }

    @Test
    void sendApnsRejectsOversizedTokenWithBadRequest() throws Exception {
        assertSendApnsRejected("iv", "cipher", "a".repeat(513));
    }

    @Test
    void sendApnsRejectsOversizedInitializationVectorWithBadRequest() throws Exception {
        assertSendApnsRejected("a".repeat(129), "cipher", "token");
    }

    @Test
    void sendApnsRejectsOversizedPayloadWithBadRequest() throws Exception {
        assertSendApnsRejected("iv", "a".repeat(4097), "token");
    }

    @Test
    void sendApnsAcceptsFieldsExactlyAtTheSizeLimits() throws Exception {
        when(apnsSendService.send(any())).thenReturn(deferred(HttpStatus.OK));

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(apnsBody("a".repeat(128), "a".repeat(4096), "a".repeat(512))))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc/def", "../3/device/x", "abc?x=1", "abc#frag", "ab cd", "abc\\n", "tok%65n", "tökén"})
    void sendApnsRejectsTokensWithCharactersOutsideTheDeviceTokenAlphabet(String token) throws Exception {
        assertSendApnsRejected("iv", "cipher", token);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0123456789abcdefABCDEF", "dQw4w9WgXcQ:APA91b-_Hx.yz", "device-token_1"})
    void sendApnsAcceptsApnsAndFcmTokenFormats(String token) throws Exception {
        when(apnsSendService.send(any())).thenReturn(deferred(HttpStatus.OK));

        MvcResult mvcResult = mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(apnsBody("iv", "cipher", token)))
                .andReturn();
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk());
    }

    @Test
    void sendFirebaseRejectsMoreThan500EntriesWithBadRequest() throws Exception {
        String entry = """
                {"initializationVector":"iv","payloadCipherText":"c","token":"t"}""";
        String body = "{\"notificationRequest\":[" + String.join(",", java.util.Collections.nCopies(501, entry)) + "]}";

        mockMvc.perform(post("/api/push_notification/send_firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(firebaseSendService);
    }

    @Test
    void requestBodiesAboveTheConfiguredLimitAreRejectedWith413() throws Exception {
        // 5 MB of otherwise well-formed JSON, above the 4 MB default: it must be refused before it is read into memory.
        String body = "{\"initializationVector\":\"iv\",\"payloadCipherText\":\"" + "a".repeat(5 * 1024 * 1024) + "\",\"token\":\"t\"}";

        mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isContentTooLarge());

        verifyNoInteractions(apnsSendService);
    }

    @Test
    void requestSizeLimitAppliesBeforeAnyFilterReadsTheBody() throws Exception {
        // Boot's form content filter reads the whole body of a PUT/PATCH/DELETE form request into a String. The size
        // limit must therefore run first and refuse the request without ever touching the body stream.
        BodyTouchTrackingRequest[] tracked = new BodyTouchTrackingRequest[1];

        mockMvc.perform(put("/api/push_notification/alive")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("a=" + "b".repeat(5 * 1024 * 1024))
                        .with(request -> tracked[0] = new BodyTouchTrackingRequest(request)))
                .andExpect(status().isContentTooLarge());

        assertThat(tracked[0].bodyTouched).as("the body stream must not be read before the size limit is enforced").isFalse();
    }

    @Test
    void multipartParsingIsDisabled() {
        assertThat(applicationContext.getBeansOfType(MultipartResolver.class)).isEmpty();
    }

    /** A request that records whether anything asked for its body stream or reader. */
    private static final class BodyTouchTrackingRequest extends MockHttpServletRequest {

        private boolean bodyTouched;

        BodyTouchTrackingRequest(MockHttpServletRequest original) {
            super(original.getServletContext(), original.getMethod(), original.getRequestURI());
            setContentType(original.getContentType());
            setContent(original.getContentAsByteArray());
        }

        @Override
        public ServletInputStream getInputStream() {
            bodyTouched = true;
            return super.getInputStream();
        }

        @Override
        public BufferedReader getReader() throws UnsupportedEncodingException {
            bodyTouched = true;
            return super.getReader();
        }
    }

    private void assertSendApnsRejected(String initializationVector, String payloadCipherText, String token) throws Exception {
        mockMvc.perform(post("/api/push_notification/send_apns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(apnsBody(initializationVector, payloadCipherText, token)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(apnsSendService);
    }

    private static String apnsBody(String initializationVector, String payloadCipherText, String token) {
        return "{\"initializationVector\":\"%s\",\"payloadCipherText\":\"%s\",\"token\":\"%s\",\"apiType\":\"IOS_V2\"}"
                .formatted(initializationVector, payloadCipherText, token);
    }

    /** Builds an already-completed DeferredResult, mirroring what the (now asynchronous) send services return. */
    private static DeferredResult<ResponseEntity<Void>> deferred(HttpStatus status) {
        DeferredResult<ResponseEntity<Void>> result = new DeferredResult<>();
        result.setResult(ResponseEntity.status(status).build());
        return result;
    }
}
