package com.cinepulse.db;

import com.cinepulse.booking.BookingStatus;
import com.cinepulse.catalog.CastRoleType;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.PaymentMode;
import com.cinepulse.common.TicketDeliveryMode;
import com.cinepulse.common.WhatsAppMode;
import com.cinepulse.coupon.DiscountType;
import com.cinepulse.notification.NotificationChannel;
import com.cinepulse.notification.NotificationEventType;
import com.cinepulse.notification.NotificationStatus;
import com.cinepulse.payment.PaymentMethod;
import com.cinepulse.payment.PaymentProviderCode;
import com.cinepulse.payment.PaymentStatus;
import com.cinepulse.refund.RefundStatus;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.show.ShowStatus;
import com.cinepulse.ticket.TicketStatus;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import jakarta.persistence.metamodel.EntityType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class EntitySchemaValidationIT extends AbstractSpringFoundationIT {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private IdempotencyKeyValidator idempotencyKeyValidator;

    @Test
    void all33TablesHaveExactMappedEntitiesValidatedByHibernate() {
        Set<EntityType<?>> entities = entityManagerFactory.getMetamodel().getEntities();
        Set<String> mappedTables = entities.stream()
                .map(entity -> entity.getJavaType().getAnnotation(Table.class).name())
                .collect(Collectors.toSet());

        List<String> pgTables = SUPERUSER_JDBC.queryForList(
                """
                SELECT tablename
                FROM pg_tables
                WHERE schemaname = 'public'
                  AND tablename <> 'flyway_schema_history'
                ORDER BY tablename
                """,
                String.class
        );

        assertThat(pgTables).hasSize(48);
        assertThat(entities).hasSize(48);
        assertThat(mappedTables).containsExactlyInAnyOrderElementsOf(pgTables);
    }

    @Test
    void noUnexpectedDuplicateCoreInfrastructureBeansExist() {
        assertThat(applicationContext.getBeanNamesForType(DataSource.class))
                .containsExactlyInAnyOrder("dataSource", "roleManagerDataSource");
        assertThat(applicationContext.getBeanNamesForType(JdbcTemplate.class))
                .containsExactlyInAnyOrder("jdbcTemplate", "roleManagerJdbcTemplate");
        assertThat(applicationContext.getBeanNamesForType(JsonMapper.class)).hasSize(1);
        assertThat(applicationContext.getBeanNamesForType(Clock.class)).hasSize(1);
    }

    @Test
    void entityEnumsMatchV1CheckConstraintsExactly() {
        assertEnumMatchesCheckConstraint("users", "ticket_mode", TicketDeliveryMode.class);
        assertEnumMatchesCheckConstraint("tickets", "delivery_mode", TicketDeliveryMode.class);
        assertEnumMatchesCheckConstraint("movie_cast", "role_type", CastRoleType.class);
        assertEnumMatchesCheckConstraint("shows", "status", ShowStatus.class);
        assertEnumMatchesCheckConstraint("show_seats", "status", ShowSeatStatus.class);
        assertEnumMatchesCheckConstraint("coupons", "discount_type", DiscountType.class);
        assertEnumMatchesCheckConstraint("bookings", "status", BookingStatus.class);
        assertEnumMatchesCheckConstraint("payments", "payment_mode", PaymentMode.class);
        assertEnumMatchesCheckConstraint("payments", "provider_code", PaymentProviderCode.class);
        assertEnumMatchesCheckConstraint("payments", "payment_method", PaymentMethod.class);
        assertEnumMatchesCheckConstraint("payments", "payment_status", PaymentStatus.class);
        assertEnumMatchesCheckConstraint("refunds", "refund_mode", PaymentMode.class);
        assertEnumMatchesCheckConstraint("refunds", "refund_status", RefundStatus.class);
        assertEnumMatchesCheckConstraint("tickets", "status", TicketStatus.class);
        assertEnumMatchesCheckConstraint("notifications", "event_type", NotificationEventType.class);
        assertEnumMatchesCheckConstraint("notifications", "channel", NotificationChannel.class);
        assertEnumMatchesCheckConstraint("notifications", "delivery_mode", WhatsAppMode.class);
        assertEnumMatchesCheckConstraint("notifications", "status", NotificationStatus.class);
    }

    @Test
    void idempotencyKeyValidatorEnforcesCanonicalUuid() {
        UUID valid = UUID.randomUUID();
        assertThat(idempotencyKeyValidator.requireUuid("  " + valid + "  ")).isEqualTo(valid);

        assertThatThrownBy(() -> idempotencyKeyValidator.requireUuid(null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> idempotencyKeyValidator.requireUuid("not-a-uuid"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> idempotencyKeyValidator.requireUuid("1-2-3-4-5"))
                .isInstanceOf(BadRequestException.class);
    }

    private <E extends Enum<E>> void assertEnumMatchesCheckConstraint(
            String tableName,
            String columnName,
            Class<E> enumType
    ) {
        String checkDef = SUPERUSER_JDBC.queryForObject(
                """
                SELECT pg_get_constraintdef(c.oid)
                FROM pg_constraint c
                JOIN pg_class t ON t.oid = c.conrelid
                JOIN pg_namespace n ON n.oid = t.relnamespace
                WHERE n.nspname = 'public'
                  AND t.relname = ?
                  AND c.contype = 'c'
                  AND (
                    pg_get_constraintdef(c.oid) ~ ('^CHECK \\(\\(' || ? || '::text = ANY')
                    OR pg_get_constraintdef(c.oid) ~ ('^CHECK \\(\\(\\(' || ? || '\\)::text = ANY')
                    OR pg_get_constraintdef(c.oid) ~ ('^CHECK \\(\\(\\(' || ? || '\\)::text = ''')
                  )
                LIMIT 1
                """,
                String.class,
                tableName,
                columnName,
                columnName,
                columnName
        );
        assertThat(checkDef).isNotNull();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("'([A-Z0-9_]+)'::").matcher(checkDef);
        java.util.Set<String> ddlValues = new java.util.HashSet<>();
        while (m.find()) {
            ddlValues.add(m.group(1));
        }
        Set<String> enumNames = Arrays.stream(enumType.getEnumConstants())
                .map(Enum::name)
                .collect(Collectors.toSet());
        assertThat(enumNames)
                .as("Java enum %s vs %s.%s CHECK (%s)", enumType.getSimpleName(), tableName, columnName, checkDef)
                .containsExactlyInAnyOrderElementsOf(ddlValues);
    }
}
