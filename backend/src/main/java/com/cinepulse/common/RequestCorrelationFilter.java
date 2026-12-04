package com.cinepulse.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Establishes a sanitized {@code requestId} per HTTP request in SLF4J MDC, request attributes,
 * and the {@code X-Request-Id} response header without logging request headers or bodies.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestCorrelationFilter extends OncePerRequestFilter {

    public static final String HEADER_NAME = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    public static final String ATTRIBUTE_NAME = RequestCorrelationFilter.class.getName() + ".REQUEST_ID";

    private static final Pattern SAFE_REQUEST_ID = Pattern.compile("^[A-Za-z0-9_.-]{8,64}$");

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String requestId = resolveRequestId(request.getHeader(HEADER_NAME));
        MDC.put(MDC_KEY, requestId);
        request.setAttribute(ATTRIBUTE_NAME, requestId);
        response.setHeader(HEADER_NAME, requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    public static String currentOrGenerate(HttpServletRequest request) {
        if (request != null) {
            Object attr = request.getAttribute(ATTRIBUTE_NAME);
            if (attr instanceof String str && StringUtils.hasText(str)) {
                return str;
            }
        }
        String mdc = MDC.get(MDC_KEY);
        if (StringUtils.hasText(mdc)) {
            return mdc;
        }
        return UUID.randomUUID().toString();
    }

    private static String resolveRequestId(String incoming) {
        if (incoming != null) {
            String trimmed = incoming.trim();
            if (SAFE_REQUEST_ID.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        return UUID.randomUUID().toString();
    }
}
