package com.cinepulse.db;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;

import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Cause-chain SQLSTATE assertion helpers for Spring Framework 7 / PostgreSQL JDBC tests.
 */
final class SqlAssertions {

    private SqlAssertions() {
    }

    static SQLException assertThrowsSqlState(String expectedSqlState, ThrowingCallable callable) {
        Throwable thrown = catchThrowable(callable);
        assertThat(thrown)
                .as("Expected SQLException with SQLState %s", expectedSqlState)
                .isNotNull();

        SQLException sqlEx = findSqlException(thrown);
        assertThat((Throwable) sqlEx)
                .as("Expected underlying SQLException with SQLState %s in cause chain of %s", expectedSqlState, thrown)
                .isNotNull();
        assertThat(sqlEx.getSQLState())
                .as("Unexpected SQLState for failure: %s", sqlEx.getMessage())
                .isEqualTo(expectedSqlState);
        return sqlEx;
    }

    static SQLException assertThrowsSqlStateContaining(
            String expectedSqlState,
            String expectedMessageFragment,
            ThrowingCallable callable
    ) {
        SQLException sqlEx = assertThrowsSqlState(expectedSqlState, callable);
        assertThat(sqlEx.getMessage()).contains(expectedMessageFragment);
        return sqlEx;
    }

    private static SQLException findSqlException(Throwable root) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = root;
        while (current != null && visited.add(current)) {
            if (current instanceof SQLException sqlEx) {
                return sqlEx;
            }
            current = current.getCause();
        }
        return null;
    }
}
