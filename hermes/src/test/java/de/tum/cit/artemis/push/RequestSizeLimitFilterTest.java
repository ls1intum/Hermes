package de.tum.cit.artemis.push;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestSizeLimitFilterTest {

    private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter(DataSize.ofBytes(100));

    @Test
    void rejectsADeclaredContentLengthAboveTheLimitWithoutCallingTheChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/push_notification/send_apns");
        request.setContent(new byte[101]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(chainCalled).isFalse();
    }

    @Test
    void letsARequestAtTheLimitThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/push_notification/send_apns");
        request.setContent(new byte[100]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, readingBody(chainCalled));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(chainCalled).isTrue();
    }

    @Test
    void stopsReadingABodyWithoutContentLengthOnceTheLimitIsExceeded() {
        // A chunked request declares no length, so the limit has to be enforced while the body is being read.
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/push_notification/send_apns") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(new byte[101]);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, readingBody(new AtomicBoolean())))
                .isInstanceOf(RequestBodyTooLargeException.class)
                .hasMessageContaining("100");
    }

    @Test
    void letsAChunkedBodyAtTheLimitThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/push_notification/send_apns") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(new byte[100]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request, response, readingBody(chainCalled));

        assertThat(chainCalled).isTrue();
    }

    private static FilterChain readingBody(AtomicBoolean chainCalled) {
        return (req, res) -> {
            chainCalled.set(true);
            ((HttpServletRequest) req).getInputStream().readAllBytes();
        };
    }
}
