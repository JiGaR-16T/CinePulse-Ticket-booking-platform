package com.cinepulse.config;

import com.cinepulse.common.RequestCorrelationFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

/**
 * Reads webhook POST payloads into memory exactly once up to a strict byte ceiling,
 * rejecting oversized payloads with RFC 9457 HTTP 413 before any downstream parsing
 * and preserving untouched raw bytes for constant-time HMAC-SHA256 verification.
 */
public class WebhookRawBodyFilter extends OncePerRequestFilter {

    public static final String RAW_BODY_ATTR = WebhookRawBodyFilter.class.getName() + ".RAW_BODY";
    private static final int READ_CHUNK_BYTES = 4096;

    private final int maxBodyBytes;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public WebhookRawBodyFilter(int maxBodyBytes, JsonMapper jsonMapper, Clock clock) {
        this.maxBodyBytes = maxBodyBytes;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public static byte[] getRawBody(HttpServletRequest request) {
        Object attr = request.getAttribute(RAW_BODY_ATTR);
        return attr instanceof byte[] bytes ? bytes : null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !HttpMethod.POST.matches(request.getMethod())
                || path == null
                || !path.startsWith("/api/v1/webhooks/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        long declaredLength = request.getContentLengthLong();
        if (declaredLength > maxBodyBytes) {
            writePayloadTooLarge(request, response);
            return;
        }

        ByteArrayOutputStream buffer = new ByteArrayOutputStream(
                declaredLength > 0 ? (int) Math.min(declaredLength, maxBodyBytes) : 1024
        );
        byte[] chunk = new byte[READ_CHUNK_BYTES];
        int totalRead = 0;
        try (ServletInputStream input = request.getInputStream()) {
            int n;
            while ((n = input.read(chunk)) != -1) {
                totalRead += n;
                if (totalRead > maxBodyBytes) {
                    writePayloadTooLarge(request, response);
                    return;
                }
                buffer.write(chunk, 0, n);
            }
        }

        byte[] rawBytes = buffer.toByteArray();
        request.setAttribute(RAW_BODY_ATTR, rawBytes);
        filterChain.doFilter(new CachedBodyRequestWrapper(request, rawBytes), response);
    }

    private void writePayloadTooLarge(HttpServletRequest request, HttpServletResponse response) throws IOException {
        HttpStatus status = HttpStatus.valueOf(413);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                status,
                "Webhook payload exceeds maximum allowed size of " + maxBodyBytes + " bytes"
        );
        problem.setType(URI.create("https://cinepulse.local/problems/413"));
        problem.setTitle("Payload Too Large");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", "PAYLOAD_TOO_LARGE");
        problem.setProperty("requestId", RequestCorrelationFilter.currentOrGenerate(request));
        problem.setProperty("timestamp", Instant.now(clock));

        response.setStatus(413);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }

    private static final class CachedBodyRequestWrapper extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequestWrapper(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return bais.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    // Synchronous cached bytes
                }

                @Override
                public int read() {
                    return bais.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return bais.read(b, off, len);
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
