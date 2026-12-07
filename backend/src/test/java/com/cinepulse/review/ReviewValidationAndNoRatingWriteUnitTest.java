package com.cinepulse.review;

import com.cinepulse.catalog.Movie;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.review.ReviewDtos.ReviewRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewValidationAndNoRatingWriteUnitTest {

    private static final Pattern MOVIES_RATING_OR_VOTES_WRITE = Pattern.compile(
            "(?is)\\bupdate\\s+(?:public\\.)?movies\\b[^;]*\\bset\\b[^;]*\\b(?:rating|votes_count)\\b"
    );

    @Test
    void applicationJavaCodeNeverMutatesMoviesRatingOrVotesCount() throws IOException {
        // Check Movie entity exposes no mutators for rating / votesCount
        List<String> forbiddenMovieSetters = Stream.of(Movie.class.getDeclaredMethods())
                .map(Method::getName)
                .filter(name -> name.equals("setRating") || name.equals("setVotesCount"))
                .toList();
        assertThat(forbiddenMovieSetters).isEmpty();

        // Scan every Java source under src/main/java for SQL writing movies.rating or movies.votes_count
        Path mainJavaRoot = Path.of("src", "main", "java");
        assertThat(Files.isDirectory(mainJavaRoot)).isTrue();

        List<String> offendingFiles = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(mainJavaRoot)) {
            for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                if (MOVIES_RATING_OR_VOTES_WRITE.matcher(content).find()) {
                    offendingFiles.add(mainJavaRoot.relativize(file).toString());
                }
            }
        }
        assertThat(offendingFiles)
                .as("Only PostgreSQL trigger trg_reviews_sync (fn_sync_movie_rating) may update movies.rating / votes_count")
                .isEmpty();
    }

    @Test
    void reviewRequestBeanValidationEnforcesRatingBoundsAndCommentLength() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            Set<ConstraintViolation<ReviewRequest>> zeroRating = validator.validate(new ReviewRequest(0, "Bad"));
            assertThat(zeroRating).isNotEmpty();

            Set<ConstraintViolation<ReviewRequest>> elevenRating = validator.validate(new ReviewRequest(11, "Too high"));
            assertThat(elevenRating).isNotEmpty();

            Set<ConstraintViolation<ReviewRequest>> nullRating = validator.validate(new ReviewRequest(null, "Missing"));
            assertThat(nullRating).isNotEmpty();

            Set<ConstraintViolation<ReviewRequest>> tooLongComment = validator.validate(
                    new ReviewRequest(8, "x".repeat(1001))
            );
            assertThat(tooLongComment).isNotEmpty();

            Set<ConstraintViolation<ReviewRequest>> validEdge = validator.validate(
                    new ReviewRequest(10, "x".repeat(1000))
            );
            assertThat(validEdge).isEmpty();
        }
    }

    @Test
    void reviewServiceRejectsOversizedPageSizeAndNegativePageIndex() {
        PlatformTransactionManager noopTx = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };

        ReviewService service = new ReviewService(
                new JdbcTemplate(),
                null,
                null,
                noopTx
        );

        assertThatThrownBy(() -> service.listMovieReviews(1L, null, -1, 5))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listMovieReviews(1L, null, 0, 51))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("50");
        assertThatThrownBy(() -> service.listAdminReviews(null, null, 9, 5, 0, 12))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("minRating");
    }
}
