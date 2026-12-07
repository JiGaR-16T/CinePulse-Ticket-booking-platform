package com.cinepulse.db;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies 100% alignment between spec Section 7 (Sections 7.1-7.4) and Spring MVC
 * registered controller endpoints under {@code com.cinepulse..}.
 */
@SpringBootTest
class SpecSection7EndpointCoverageIT extends AbstractSpringFoundationIT {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    void registeredControllerEndpointsMatchSpecSection7Exactly() throws Exception {
        Set<String> expectedEndpoints = loadSpecEndpoints();
        Set<String> actualEndpoints = new TreeSet<>();
        List<String> duplicateEndpoints = new java.util.ArrayList<>();

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod handlerMethod = entry.getValue();
            if (!handlerMethod.getBeanType().getPackageName().startsWith("com.cinepulse")) {
                continue;
            }
            RequestMappingInfo info = entry.getKey();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            Set<String> patterns = info.getPatternValues();

            for (String pattern : patterns) {
                for (RequestMethod method : methods) {
                    String signature = method.name() + " " + pattern;
                    if (!actualEndpoints.add(signature)) {
                        duplicateEndpoints.add(signature);
                    }
                }
            }
        }

        assertThat(duplicateEndpoints)
                .as("No duplicate HTTP method + path registrations in com.cinepulse controllers")
                .isEmpty();

        Set<String> missingFromBackend = new TreeSet<>(expectedEndpoints);
        missingFromBackend.removeAll(actualEndpoints);

        Set<String> extraInBackend = new TreeSet<>(actualEndpoints);
        extraInBackend.removeAll(expectedEndpoints);

        assertThat(missingFromBackend)
                .as("All Section 7 spec endpoints must be registered")
                .isEmpty();
        assertThat(extraInBackend)
                .as("No undocumented /api/v1 endpoints should exist outside spec Section 7")
                .isEmpty();
        assertThat(actualEndpoints.size()).isEqualTo(expectedEndpoints.size());
    }

    private static Set<String> loadSpecEndpoints() throws Exception {
        try (var stream = SpecSection7EndpointCoverageIT.class.getResourceAsStream("/spec-section7-endpoints.txt")) {
            assertThat(stream).isNotNull();
            String raw = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            Set<String> lines = new LinkedHashSet<>();
            for (String line : raw.split("\\R")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    lines.add(trimmed);
                }
            }
            return lines;
        }
    }
}
