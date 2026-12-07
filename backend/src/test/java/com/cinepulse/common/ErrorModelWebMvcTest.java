package com.cinepulse.common;

import com.cinepulse.config.CoreBeansConfig;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ErrorModelWebMvcTest.DummyErrorController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({
        CoreBeansConfig.class,
        GlobalExceptionHandler.class,
        RequestCorrelationFilter.class,
        ErrorModelWebMvcTest.DummyErrorController.class
})
@ActiveProfiles("foundation-smoke")
class ErrorModelWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    record SampleRequest(@NotBlank String name, @Min(1) int count) {
    }

    @Validated
    @RestController
    static class DummyErrorController {

        @GetMapping("/test/errors/bad-request")
        void badRequest() {
            throw new BadRequestException("Bad input provided");
        }

        @GetMapping("/test/errors/unauthorized")
        void unauthorized() {
            throw new UnauthorizedException("Invalid credentials");
        }

        @GetMapping("/test/errors/forbidden")
        void forbidden() {
            throw new ForbiddenException("Insufficient privilege");
        }

        @GetMapping("/test/errors/not-found")
        void notFound() {
            throw new NotFoundException("Movie was not found");
        }

        @GetMapping("/test/errors/conflict")
        void conflict() {
            throw new ConflictException("Seat already locked");
        }

        @GetMapping("/test/errors/gone")
        void gone() {
            throw new GoneException("Reset token expired");
        }

        @GetMapping("/test/errors/rate-limit")
        void rateLimit() {
            throw new TooManyRequestsException("Too many attempts", 42L);
        }

        @GetMapping("/test/errors/unavailable")
        void unavailable() {
            throw new ServiceUnavailableException("Downstream unavailable");
        }

        @PostMapping("/test/errors/validated")
        String validated(@Valid @RequestBody SampleRequest body) {
            return body.name();
        }

        @GetMapping("/test/errors/constraint-violation")
        void constraintViolation() {
            throw new ConstraintViolationException("Invalid parameter", Set.of());
        }

        @GetMapping("/test/errors/header")
        String missingHeader(@RequestHeader("Idempotency-Key") String key) {
            return key;
        }

        @GetMapping("/test/errors/type-mismatch")
        long mismatch(@RequestParam("id") Long id) {
            return id;
        }

        @GetMapping("/test/errors/unique-violation")
        void uniqueViolation() {
            SQLException sqlEx = new SQLException(
                    "ERROR: duplicate key value violates unique constraint \"users_email_key\" DETAIL: Key (email)=(secret@x) already exists",
                    "23505"
            );
            throw new DataIntegrityViolationException("could not execute statement; SQL [insert into users...]", sqlEx);
        }

        @GetMapping("/test/errors/trigger-violation")
        void triggerViolation() {
            SQLException sqlEx = new SQLException(
                    "Payment-before-confirmation violation: booking 99 requires SUCCESS payment",
                    "P0001"
            );
            throw new TransactionSystemException(
                    "Could not commit JPA transaction",
                    new JpaSystemException(new jakarta.persistence.PersistenceException("trigger error", sqlEx))
            );
        }

        @GetMapping("/test/errors/redis-down")
        void redisDown() {
            throw new RedisConnectionFailureException("Unable to connect to redis://127.0.0.1:6379");
        }

        @GetMapping("/test/errors/runtime")
        void runtime() {
            throw new RuntimeException("SENSITIVE_DB_SQL_LEAK SELECT * FROM users");
        }
    }

    @Test
    void apiExceptionsMapToExpectedRfc9457StatusCodes() throws Exception {
        mockMvc.perform(get("/test/errors/bad-request"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());

        mockMvc.perform(get("/test/errors/unauthorized"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/test/errors/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/test/errors/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/test/errors/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(get("/test/errors/gone"))
                .andExpect(status().isGone())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("GONE"));

        mockMvc.perform(get("/test/errors/rate-limit"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));

        mockMvc.perform(get("/test/errors/unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    void validationAndBindingFailuresReturn400WithSafeDetails() throws Exception {
        mockMvc.perform(post("/test/errors/validated")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"count\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors.length()").value(2));

        mockMvc.perform(post("/test/errors/validated")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Aarav\",\"count\":2,\"roleId\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNKNOWN_PROPERTY"))
                .andExpect(jsonPath("$.detail").value(containsString("roleId")));

        mockMvc.perform(get("/test/errors/constraint-violation"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/test/errors/header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        mockMvc.perform(get("/test/errors/type-mismatch").param("id", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void sqlAndTriggerExceptionsMapTo409WithoutSqlOrStackTraceLeak() throws Exception {
        mockMvc.perform(get("/test/errors/unique-violation"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"))
                .andExpect(content().string(not(containsString("users_email_key"))))
                .andExpect(content().string(not(containsString("secret@x"))))
                .andExpect(content().string(not(containsString("insert into"))));

        mockMvc.perform(get("/test/errors/trigger-violation"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_CONFLICT"))
                .andExpect(jsonPath("$.detail").value("Booking confirmation requires a settled successful payment"))
                .andExpect(content().string(not(containsString("booking 99"))));
    }

    @Test
    void redisConnectionFailuresMapTo503WithoutConnectionDetails() throws Exception {
        mockMvc.perform(get("/test/errors/redis-down"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("6379"))));
    }

    @Test
    void unhandledRuntimeExceptionReturns500WithGenericMessageAndRequestId() throws Exception {
        mockMvc.perform(get("/test/errors/runtime"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(content().string(not(containsString("SENSITIVE_DB_SQL_LEAK"))))
                .andExpect(content().string(not(containsString("RuntimeException"))));
    }

    @Test
    void unmappedRouteReturns404NotFoundProblemDetail() throws Exception {
        mockMvc.perform(get("/test/errors/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
