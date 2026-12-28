package com.cinepulse.common;

import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.net.URI;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Central RFC 9457 {@link ProblemDetail} exception mapper emitting {@code application/problem+json}
 * responses with {@code code}, {@code requestId}, and safe user-facing messages (never exposing SQL,
 * constraint definitions, secrets, or stack traces).
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    private final Clock clock;

    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    public record ValidationFieldError(String field, String message) {
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException ex, HttpServletRequest request) {
        ProblemDetail problem = baseProblem(ex.getStatus(), ex.getCode(), ex.getMessage(), request);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(PROBLEM_JSON);
        if (ex instanceof TooManyRequestsException rateEx) {
            headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(rateEx.getRetryAfterSeconds()));
        }
        return ResponseEntity.status(ex.getStatus()).headers(headers).body(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        List<ValidationFieldError> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(GlobalExceptionHandler::toFieldError)
                .toList();
        ProblemDetail problem = baseProblem(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "Request validation failed",
                request
        );
        problem.setProperty("errors", errors);
        return problemResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(
            ConstraintViolationException ex,
            HttpServletRequest request
    ) {
        List<ValidationFieldError> errors = ex.getConstraintViolations()
                .stream()
                .map(GlobalExceptionHandler::toConstraintError)
                .toList();
        ProblemDetail problem = baseProblem(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "Request constraint validation failed",
                request
        );
        problem.setProperty("errors", errors);
        return problemResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleNotReadable(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        UnrecognizedPropertyException unrecognized = findCause(ex, UnrecognizedPropertyException.class);
        if (unrecognized != null) {
            ProblemDetail problem = baseProblem(
                    HttpStatus.BAD_REQUEST,
                    "UNKNOWN_PROPERTY",
                    "Request body contains an unknown property: " + unrecognized.getPropertyName(),
                    request
            );
            return problemResponse(HttpStatus.BAD_REQUEST, problem);
        }
        ProblemDetail problem = baseProblem(
                HttpStatus.BAD_REQUEST,
                "MALFORMED_REQUEST",
                "Malformed JSON request body",
                request
        );
        return problemResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler({
            MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ProblemDetail> handleBadRequestBinding(Exception ex, HttpServletRequest request) {
        String detail;
        if (ex instanceof MissingRequestHeaderException headerEx) {
            detail = "Missing required header: " + headerEx.getHeaderName();
        } else if (ex instanceof MissingServletRequestParameterException paramEx) {
            detail = "Missing required parameter: " + paramEx.getParameterName();
        } else if (ex instanceof MethodArgumentTypeMismatchException mismatchEx) {
            detail = "Invalid value for parameter: " + mismatchEx.getName();
        } else {
            detail = "Invalid request parameters";
        }
        ProblemDetail problem = baseProblem(HttpStatus.BAD_REQUEST, "BAD_REQUEST", detail, request);
        return problemResponse(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = baseProblem(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "UNSUPPORTED_MEDIA_TYPE",
                "Unsupported request Content-Type",
                request
        );
        return problemResponse(HttpStatus.UNSUPPORTED_MEDIA_TYPE, problem);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = baseProblem(
                HttpStatus.METHOD_NOT_ALLOWED,
                "METHOD_NOT_ALLOWED",
                "HTTP method " + ex.getMethod() + " is not supported for this endpoint",
                request
        );
        return problemResponse(HttpStatus.METHOD_NOT_ALLOWED, problem);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResourceFound(
            NoResourceFoundException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = baseProblem(
                HttpStatus.NOT_FOUND,
                "NOT_FOUND",
                "Requested endpoint was not found",
                request
        );
        return problemResponse(HttpStatus.NOT_FOUND, problem);
    }

    @ExceptionHandler({PessimisticLockingFailureException.class, CannotAcquireLockException.class})
    public ResponseEntity<ProblemDetail> handleLockConflict(Exception ex, HttpServletRequest request) {
        log.warn("Lock contention during request: {}", ex.getClass().getSimpleName());
        ProblemDetail problem = baseProblem(
                HttpStatus.CONFLICT,
                "LOCK_CONFLICT",
                "Resource is currently locked by another concurrent operation; please retry",
                request
        );
        return problemResponse(HttpStatus.CONFLICT, problem);
    }

    @ExceptionHandler(QueryTimeoutException.class)
    public ResponseEntity<ProblemDetail> handleQueryTimeout(QueryTimeoutException ex, HttpServletRequest request) {
        log.warn("Database query timeout: {}", ex.getClass().getSimpleName());
        ProblemDetail problem = baseProblem(
                HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICE_UNAVAILABLE",
                "Database operation timed out; please retry shortly",
                request
        );
        return problemResponse(HttpStatus.SERVICE_UNAVAILABLE, problem);
    }

    @ExceptionHandler({
            DataIntegrityViolationException.class,
            TransactionSystemException.class,
            PersistenceException.class,
            DataAccessException.class
    })
    public ResponseEntity<ProblemDetail> handlePersistenceExceptions(Exception ex, HttpServletRequest request) {
        if (findCause(ex, RedisConnectionFailureException.class) != null
                || findCause(ex, io.lettuce.core.RedisException.class) != null) {
            log.warn("Redis service failure during request: {}", ex.getClass().getSimpleName());
            ProblemDetail p = baseProblem(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "SERVICE_UNAVAILABLE",
                    "Cache or token store temporarily unavailable",
                    request
            );
            return problemResponse(HttpStatus.SERVICE_UNAVAILABLE, p);
        }
        SQLException sqlEx = findCause(ex, SQLException.class);
        if (sqlEx != null && sqlEx.getSQLState() != null) {
            String state = sqlEx.getSQLState();
            switch (state) {
                case "23505" -> {
                    String constraint = resolveConstraintName(ex, sqlEx);
                    ProblemDetail p = baseProblem(
                            HttpStatus.CONFLICT,
                            mapUniqueConstraintCode(constraint),
                            "A conflicting resource already exists",
                            request
                    );
                    return problemResponse(HttpStatus.CONFLICT, p);
                }
                case "23503" -> {
                    String constraint = resolveConstraintName(ex, sqlEx);
                    ProblemDetail p = baseProblem(
                            HttpStatus.CONFLICT,
                            mapForeignKeyConstraintCode(constraint),
                            "Operation conflicts with referenced records",
                            request
                    );
                    return problemResponse(HttpStatus.CONFLICT, p);
                }
                case "23514" -> {
                    ProblemDetail p = baseProblem(
                            HttpStatus.CONFLICT,
                            "CONSTRAINT_VIOLATION",
                            "Operation violates a data integrity constraint",
                            request
                    );
                    return problemResponse(HttpStatus.CONFLICT, p);
                }
                case "23P01" -> {
                    ProblemDetail p = baseProblem(
                            HttpStatus.CONFLICT,
                            "SHOW_OVERLAP",
                            "Show time overlaps with an existing screening on this screen",
                            request
                    );
                    return problemResponse(HttpStatus.CONFLICT, p);
                }
                case "40P01", "55P03" -> {
                    ProblemDetail p = baseProblem(
                            HttpStatus.CONFLICT,
                            "LOCK_CONFLICT",
                            "Resource is busy due to concurrent modification; please retry",
                            request
                    );
                    return problemResponse(HttpStatus.CONFLICT, p);
                }
                case "57014" -> {
                    ProblemDetail p = baseProblem(
                            HttpStatus.SERVICE_UNAVAILABLE,
                            "SERVICE_UNAVAILABLE",
                            "Database operation timed out; please retry shortly",
                            request
                    );
                    return problemResponse(HttpStatus.SERVICE_UNAVAILABLE, p);
                }
                case "P0001" -> {
                    ProblemDetail p = baseProblem(
                            HttpStatus.CONFLICT,
                            "BUSINESS_RULE_CONFLICT",
                            safeTriggerMessage(sqlEx.getMessage()),
                            request
                    );
                    return problemResponse(HttpStatus.CONFLICT, p);
                }
                default -> {
                    // Fall through to generic handling without exposing SQL text
                }
            }
        }
        if (ex instanceof DataIntegrityViolationException) {
            ProblemDetail p = baseProblem(
                    HttpStatus.CONFLICT,
                    "DATA_INTEGRITY_CONFLICT",
                    "Operation conflicts with database integrity rules",
                    request
            );
            return problemResponse(HttpStatus.CONFLICT, p);
        }
        log.error("Unhandled persistence failure: {}", ex.getClass().getSimpleName());
        ProblemDetail p = baseProblem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "An unexpected internal error occurred",
                request
        );
        return problemResponse(HttpStatus.INTERNAL_SERVER_ERROR, p);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        ProblemDetail problem = baseProblem(
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED",
                "Authentication is required to access this resource",
                request
        );
        return problemResponse(HttpStatus.UNAUTHORIZED, problem);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        ProblemDetail problem = baseProblem(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Access is denied",
                request
        );
        return problemResponse(HttpStatus.FORBIDDEN, problem);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleGeneric(Exception ex, HttpServletRequest request) {
        Throwable cause = ex.getCause();
        StackTraceElement[] frames = (cause != null ? cause : ex).getStackTrace();
        String topFrame = frames != null && frames.length > 0 ? frames[0].toString() : "none";
        log.error("Unhandled exception type={} cause={} path={} at={}",
                ex.getClass().getSimpleName(),
                cause != null ? cause.getClass().getName() : "none",
                request.getRequestURI(),
                topFrame);
        ProblemDetail problem = baseProblem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "An unexpected internal error occurred",
                request
        );
        return problemResponse(HttpStatus.INTERNAL_SERVER_ERROR, problem);
    }

    private ProblemDetail baseProblem(
            HttpStatus status,
            String code,
            String detail,
            HttpServletRequest request
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://cinepulse.local/problems/" + status.value()));
        problem.setTitle(status.getReasonPhrase());
        if (request != null && request.getRequestURI() != null) {
            problem.setInstance(URI.create(request.getRequestURI()));
        }
        problem.setProperty("code", code);
        problem.setProperty("requestId", RequestCorrelationFilter.currentOrGenerate(request));
        problem.setProperty("timestamp", Instant.now(clock));
        return problem;
    }

    private static ResponseEntity<ProblemDetail> problemResponse(HttpStatus status, ProblemDetail problem) {
        return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(problem);
    }

    private static ValidationFieldError toFieldError(FieldError fe) {
        String message = fe.getDefaultMessage() == null ? "Invalid value" : fe.getDefaultMessage();
        return new ValidationFieldError(fe.getField(), message);
    }

    private static ValidationFieldError toConstraintError(ConstraintViolation<?> cv) {
        String path = cv.getPropertyPath() == null ? "value" : cv.getPropertyPath().toString();
        return new ValidationFieldError(path, cv.getMessage());
    }

    private static String safeTriggerMessage(String raw) {
        if (raw == null) {
            return "Operation violates a database business rule";
        }
        if (raw.contains("Payment-before-confirmation")) {
            return "Booking confirmation requires a settled successful payment";
        }
        if (raw.contains("Seat coupling")) {
            return "Seat hold or booking ownership state is inconsistent";
        }
        if (raw.contains("Seat lifecycle")) {
            return "Invalid seat state transition";
        }
        if (raw.contains("Booking lifecycle")) {
            return "Invalid booking state transition";
        }
        if (raw.contains("Ticket immutability") || raw.contains("Ticket violation")) {
            return "Ticket lifecycle or immutability rule violated";
        }
        if (raw.contains("Coupon per-user")) {
            return "Coupon per-user redemption limit exceeded";
        }
        if (raw.contains("Coupon")) {
            return "Coupon validity or usage rule violated";
        }
        if (raw.contains("Full-refund") || raw.contains("Amount mismatch") || raw.contains("Refund denied")) {
            return "Payment or refund amount rule violated";
        }
        if (raw.contains("Immutability") || raw.contains("State-machine")) {
            return "Terminal or immutable record cannot be modified";
        }
        if (raw.contains("Security") || raw.contains("Authorization")) {
            return "Security policy constraint violated";
        }
        return "Operation violates a database business rule";
    }

    private static String resolveConstraintName(Throwable root, SQLException sqlEx) {
        org.hibernate.exception.ConstraintViolationException hibernateCve =
                findCause(root, org.hibernate.exception.ConstraintViolationException.class);
        if (hibernateCve != null && hibernateCve.getConstraintName() != null) {
            return hibernateCve.getConstraintName().toLowerCase(java.util.Locale.ROOT);
        }
        String msg = sqlEx != null ? sqlEx.getMessage() : null;
        return msg != null ? msg.toLowerCase(java.util.Locale.ROOT) : "";
    }

    private static String mapUniqueConstraintCode(String constraintOrMsg) {
        if (constraintOrMsg.contains("uq_cities_name_state")) return "DUPLICATE_CITY";
        if (constraintOrMsg.contains("genres_name_key")) return "DUPLICATE_GENRE";
        if (constraintOrMsg.contains("languages_code_key") || constraintOrMsg.contains("languages_name_key")) {
            return "DUPLICATE_LANGUAGE";
        }
        if (constraintOrMsg.contains("formats_code_key") || constraintOrMsg.contains("formats_name_key")) {
            return "DUPLICATE_FORMAT";
        }
        if (constraintOrMsg.contains("uq_screens_th_name")) return "DUPLICATE_SCREEN";
        if (constraintOrMsg.contains("seat_categories_name_key")) return "DUPLICATE_SEAT_CATEGORY";
        if (constraintOrMsg.contains("uq_seats_rc") || constraintOrMsg.contains("uq_seats_num")) return "DUPLICATE_SEAT";
        return "DUPLICATE_RESOURCE";
    }

    private static String mapForeignKeyConstraintCode(String constraintOrMsg) {
        if (constraintOrMsg.contains("theaters_city_id_fkey")) return "CITY_HAS_THEATERS";
        if (constraintOrMsg.contains("movie_genres_genre_id_fkey")) return "GENRE_IN_USE";
        if (constraintOrMsg.contains("movie_languages_language_id_fkey")
                || constraintOrMsg.contains("shows_language_id_fkey")
                || constraintOrMsg.contains("fk_sh_movie_lang")) {
            return "LANGUAGE_IN_USE";
        }
        if (constraintOrMsg.contains("fk_sh_screen_fmt")) return "SCREEN_FORMAT_IN_USE";
        if (constraintOrMsg.contains("movie_formats_format_id_fkey")
                || constraintOrMsg.contains("screen_formats_format_id_fkey")
                || constraintOrMsg.contains("shows_format_id_fkey")
                || constraintOrMsg.contains("fk_sh_movie_fmt")) {
            return "FORMAT_IN_USE";
        }
        if (constraintOrMsg.contains("shows_movie_id_fkey") || constraintOrMsg.contains("reviews_movie_id_fkey")) {
            return "MOVIE_IN_USE";
        }
        if (constraintOrMsg.contains("shows_screen_id_fkey")) return "SCREEN_IN_USE";
        if (constraintOrMsg.contains("seats_seat_category_id_fkey")) return "SEAT_CATEGORY_IN_USE";
        if (constraintOrMsg.contains("fk_ss_seat_screen") || constraintOrMsg.contains("show_seats_seat_id_fkey")) {
            return "SEAT_IN_USE";
        }
        return "REFERENCE_CONFLICT";
    }

    private static <T extends Throwable> T findCause(Throwable root, Class<T> targetType) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = root;
        while (current != null && visited.add(current)) {
            if (targetType.isInstance(current)) {
                return targetType.cast(current);
            }
            current = current.getCause();
        }
        return null;
    }
}
