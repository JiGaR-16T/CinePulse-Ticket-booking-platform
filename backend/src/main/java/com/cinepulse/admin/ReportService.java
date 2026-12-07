package com.cinepulse.admin;

import com.cinepulse.admin.ReportDtos.DailyTrendDto;
import com.cinepulse.admin.ReportDtos.DashboardStatsDto;
import com.cinepulse.admin.ReportDtos.ExportReportType;
import com.cinepulse.admin.ReportDtos.OccupancyReportDto;
import com.cinepulse.admin.ReportDtos.ShowOccupancyRowDto;
import com.cinepulse.admin.ReportDtos.ShowRevenueRowDto;
import com.cinepulse.admin.ReportDtos.ShowsRevenueReportDto;
import com.cinepulse.admin.ReportDtos.TopMovieRevenueDto;
import com.cinepulse.common.BadRequestException;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fan-out-safe analytical dashboard, show revenue, occupancy, and CSV export service using
 * Section 8.6 multi-stage CTEs isolating payments, refunds, and booking/show seat counts.
 */
@Service
@Profile("!foundation-smoke")
public class ReportService {

    private static final int DEFAULT_RANGE_DAYS = 30;
    private static final int MAX_DATE_RANGE_DAYS = 366;
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private static final String RESOLVE_CITY_TIMEZONE_SQL = """
            SELECT COALESCE(
                (SELECT t.timezone FROM public.theaters t
                 WHERE t.city_id = ? AND t.is_active = TRUE
                 ORDER BY t.id ASC LIMIT 1),
                'Asia/Kolkata'
            )
            """;

    private static final String DASHBOARD_FINANCIAL_CTE_PREFIX = """
            WITH booking_payments AS (
                SELECT p.booking_id,
                       COALESCE(SUM(CASE WHEN p.payment_status = 'SUCCESS' THEN p.amount ELSE 0 END), 0.00) AS gross_collected
                FROM public.payments p
                GROUP BY p.booking_id
            ),
            booking_refunds AS (
                SELECT r.booking_id,
                       COALESCE(SUM(CASE WHEN r.refund_status = 'PROCESSED' THEN r.amount ELSE 0 END), 0.00) AS processed_refunds
                FROM public.refunds r
                GROUP BY r.booking_id
            ),
            booking_tickets AS (
                SELECT bs.booking_id, COUNT(*) AS seat_count
                FROM public.booking_seats bs
                GROUP BY bs.booking_id
            ),
            scoped_bookings AS (
                SELECT b.id AS booking_id,
                       b.status,
                       b.created_at,
                       m.id AS movie_id,
                       m.title AS movie_title,
                       COALESCE(bp.gross_collected, 0.00) AS gross_collected,
                       COALESCE(br.processed_refunds, 0.00) AS processed_refunds,
                       CASE WHEN b.status = 'CONFIRMED' THEN COALESCE(bt.seat_count, 0) ELSE 0 END AS confirmed_seats
                FROM public.bookings b
                INNER JOIN public.shows sh ON sh.id = b.show_id
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                LEFT JOIN booking_payments bp ON bp.booking_id = b.id
                LEFT JOIN booking_refunds br ON br.booking_id = b.id
                LEFT JOIN booking_tickets bt ON bt.booking_id = b.id
                WHERE b.created_at >= ? AND b.created_at < ?
            """;

    private static final String SHOWS_OCCUPANCY_KPI_SQL = """
            WITH show_seat_agg AS (
                SELECT ss.show_id,
                       COUNT(*) AS total_seats,
                       COUNT(*) FILTER (WHERE ss.status = 'BOOKED') AS booked_seats
                FROM public.show_seats ss
                GROUP BY ss.show_id
            )
            SELECT COUNT(sh.id) FILTER (WHERE sh.status = 'SCHEDULED') AS active_shows,
                   COALESCE(SUM(ssa.booked_seats), 0) AS booked_seats,
                   COALESCE(SUM(ssa.total_seats), 0) AS total_seats
            FROM public.shows sh
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            LEFT JOIN show_seat_agg ssa ON ssa.show_id = sh.id
            WHERE sh.status <> 'CANCELLED'
              AND (sh.start_at AT TIME ZONE t.timezone)::date >= ?
              AND (sh.start_at AT TIME ZONE t.timezone)::date <= ?
            """;

    private static final String SHOWS_REVENUE_CTE = """
            WITH booking_payments AS (
                SELECT p.booking_id,
                       COALESCE(SUM(CASE WHEN p.payment_status = 'SUCCESS' THEN p.amount ELSE 0 END), 0.00) AS gross_collected
                FROM public.payments p
                GROUP BY p.booking_id
            ),
            booking_refunds AS (
                SELECT r.booking_id,
                       COALESCE(SUM(CASE WHEN r.refund_status = 'PROCESSED' THEN r.amount ELSE 0 END), 0.00) AS processed_refunds,
                       COALESCE(SUM(CASE WHEN r.refund_status = 'INITIATED' THEN r.amount ELSE 0 END), 0.00) AS pending_refunds,
                       COUNT(*) FILTER (WHERE r.refund_status = 'FAILED') AS failed_refund_attempts
                FROM public.refunds r
                GROUP BY r.booking_id
            ),
            booking_tickets AS (
                SELECT bs.booking_id, COUNT(*) AS seat_count
                FROM public.booking_seats bs
                GROUP BY bs.booking_id
            ),
            show_financials AS (
                SELECT b.show_id,
                       COUNT(*) FILTER (WHERE b.status = 'CONFIRMED') AS confirmed_bookings,
                       COUNT(*) FILTER (WHERE b.status = 'CANCELLED' AND COALESCE(bp.gross_collected, 0.00) > 0) AS cancelled_paid_bookings,
                       COALESCE(SUM(CASE WHEN b.status = 'CONFIRMED' THEN COALESCE(bt.seat_count, 0) ELSE 0 END), 0) AS tickets_sold,
                       COALESCE(SUM(COALESCE(bp.gross_collected, 0.00)), 0.00) AS gross_collected,
                       COALESCE(SUM(COALESCE(br.processed_refunds, 0.00)), 0.00) AS processed_refunds,
                       COALESCE(SUM(COALESCE(br.pending_refunds, 0.00)), 0.00) AS pending_refunds,
                       COALESCE(SUM(COALESCE(br.failed_refund_attempts, 0)), 0) AS failed_refund_attempts
                FROM public.bookings b
                LEFT JOIN booking_payments bp ON bp.booking_id = b.id
                LEFT JOIN booking_refunds br ON br.booking_id = b.id
                LEFT JOIN booking_tickets bt ON bt.booking_id = b.id
                GROUP BY b.show_id
            )
            SELECT sh.id AS show_id,
                   m.id AS movie_id,
                   m.title AS movie_title,
                   t.id AS theater_id,
                   t.name AS theater_name,
                   c.name AS city_name,
                   sc.name AS screen_name,
                   f.code AS format_code,
                   l.code AS language_code,
                   sh.start_at,
                   sh.status AS show_status,
                   COALESCE(sf.confirmed_bookings, 0) AS confirmed_bookings,
                   COALESCE(sf.cancelled_paid_bookings, 0) AS cancelled_paid_bookings,
                   COALESCE(sf.tickets_sold, 0) AS tickets_sold,
                   COALESCE(sf.gross_collected, 0.00) AS gross_collected,
                   COALESCE(sf.processed_refunds, 0.00) AS processed_refunds,
                   COALESCE(sf.pending_refunds, 0.00) AS pending_refunds,
                   COALESCE(sf.failed_refund_attempts, 0) AS failed_refund_attempts,
                   COALESCE(sf.gross_collected, 0.00) - COALESCE(sf.processed_refunds, 0.00) AS net_collected
            FROM public.shows sh
            INNER JOIN public.movies m ON m.id = sh.movie_id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            INNER JOIN public.cities c ON c.id = t.city_id
            INNER JOIN public.formats f ON f.id = sh.format_id
            INNER JOIN public.languages l ON l.id = sh.language_id
            LEFT JOIN show_financials sf ON sf.show_id = sh.id
            WHERE (sh.start_at AT TIME ZONE t.timezone)::date >= ?
              AND (sh.start_at AT TIME ZONE t.timezone)::date <= ?
            """;

    private static final String OCCUPANCY_REPORT_SQL = """
            WITH show_seat_agg AS (
                SELECT ss.show_id,
                       COUNT(*) AS total_seats,
                       COUNT(*) FILTER (WHERE ss.status = 'BOOKED') AS booked_seats,
                       COUNT(*) FILTER (WHERE ss.status = 'HOLD' AND ss.hold_expires_at > NOW()) AS held_seats,
                       COUNT(*) FILTER (
                           WHERE ss.status = 'AVAILABLE'
                              OR (ss.status = 'HOLD' AND ss.hold_expires_at <= NOW())
                       ) AS available_seats
                FROM public.show_seats ss
                GROUP BY ss.show_id
            )
            SELECT sh.id AS show_id,
                   m.id AS movie_id,
                   m.title AS movie_title,
                   t.id AS theater_id,
                   t.name AS theater_name,
                   c.name AS city_name,
                   sc.name AS screen_name,
                   sh.start_at,
                   sh.status AS show_status,
                   COALESCE(ssa.total_seats, 0) AS total_seats,
                   COALESCE(ssa.booked_seats, 0) AS booked_seats,
                   COALESCE(ssa.held_seats, 0) AS held_seats,
                   COALESCE(ssa.available_seats, 0) AS available_seats
            FROM public.shows sh
            INNER JOIN public.movies m ON m.id = sh.movie_id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            INNER JOIN public.cities c ON c.id = t.city_id
            LEFT JOIN show_seat_agg ssa ON ssa.show_id = sh.id
            WHERE (sh.start_at AT TIME ZONE t.timezone)::date >= ?
              AND (sh.start_at AT TIME ZONE t.timezone)::date <= ?
            """;

    private static final String MOVIES_REVENUE_REPORT_SQL = """
            WITH booking_payments AS (
                SELECT p.booking_id,
                       COALESCE(SUM(CASE WHEN p.payment_status = 'SUCCESS' THEN p.amount ELSE 0 END), 0.00) AS gross_collected
                FROM public.payments p
                GROUP BY p.booking_id
            ),
            booking_refunds AS (
                SELECT r.booking_id,
                       COALESCE(SUM(CASE WHEN r.refund_status = 'PROCESSED' THEN r.amount ELSE 0 END), 0.00) AS processed_refunds,
                       COALESCE(SUM(CASE WHEN r.refund_status = 'INITIATED' THEN r.amount ELSE 0 END), 0.00) AS pending_refunds,
                       COUNT(*) FILTER (WHERE r.refund_status = 'FAILED') AS failed_refund_attempts
                FROM public.refunds r
                GROUP BY r.booking_id
            ),
            booking_financials AS (
                SELECT b.id AS booking_id,
                       b.show_id,
                       b.status AS booking_status,
                       COALESCE(bp.gross_collected, 0.00) AS gross_collected,
                       COALESCE(br.processed_refunds, 0.00) AS processed_refunds,
                       COALESCE(br.pending_refunds, 0.00) AS pending_refunds,
                       COALESCE(br.failed_refund_attempts, 0) AS failed_refund_attempts
                FROM public.bookings b
                LEFT JOIN booking_payments bp ON bp.booking_id = b.id
                LEFT JOIN booking_refunds br ON br.booking_id = b.id
                WHERE COALESCE(bp.gross_collected, 0.00) > 0 OR COALESCE(br.processed_refunds, 0.00) > 0
            )
            SELECT m.id AS movie_id,
                   m.title AS movie_title,
                   COUNT(DISTINCT bf.booking_id) FILTER (WHERE bf.booking_status = 'CONFIRMED') AS confirmed_bookings,
                   COUNT(DISTINCT bf.booking_id) FILTER (WHERE bf.booking_status = 'CANCELLED' AND bf.gross_collected > 0) AS cancelled_paid_bookings,
                   COALESCE(SUM(bf.gross_collected), 0.00) AS gross_collected,
                   COALESCE(SUM(bf.processed_refunds), 0.00) AS processed_refunds,
                   COALESCE(SUM(bf.pending_refunds), 0.00) AS pending_refunds,
                   COALESCE(SUM(bf.failed_refund_attempts), 0) AS failed_refund_attempts,
                   COALESCE(SUM(bf.gross_collected - bf.processed_refunds), 0.00) AS net_collected
            FROM public.movies m
            INNER JOIN public.shows sh ON sh.movie_id = m.id
            INNER JOIN public.screens sc ON sc.id = sh.screen_id
            INNER JOIN public.theaters t ON t.id = sc.theater_id
            LEFT JOIN booking_financials bf ON bf.show_id = sh.id
            WHERE (sh.start_at AT TIME ZONE t.timezone)::date >= ?
              AND (sh.start_at AT TIME ZONE t.timezone)::date <= ?
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readOnlyTx;

    public ReportService(JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    public record CsvExportResult(String filename, byte[] content) {
    }

    private record DateWindow(LocalDate from, LocalDate to, ZoneId zoneId, Instant startInclusive, Instant endExclusive) {
    }

    public DashboardStatsDto getDashboardStats(LocalDate from, LocalDate to, Long cityId) {
        validateOptionalCityId(cityId);
        return readOnlyTx.execute(txStatus -> {
            DateWindow window = resolveDateWindow(from, to, cityId);
            String cityFilter = cityId != null ? " AND t.city_id = ?" : "";

            List<Object> baseParams = new ArrayList<>();
            baseParams.add(Timestamp.from(window.startInclusive()));
            baseParams.add(Timestamp.from(window.endExclusive()));
            if (cityId != null) {
                baseParams.add(cityId);
            }

            Map<String, Object> finTotals = jdbcTemplate.queryForMap(
                    DASHBOARD_FINANCIAL_CTE_PREFIX + cityFilter + """
                            )
                            SELECT COALESCE(SUM(gross_collected), 0.00) AS gross_revenue,
                                   COALESCE(SUM(processed_refunds), 0.00) AS refunded_amount,
                                   COUNT(*) FILTER (WHERE status = 'CONFIRMED') AS bookings_count,
                                   COUNT(*) FILTER (WHERE status = 'CANCELLED') AS cancelled_bookings_count,
                                   COALESCE(SUM(confirmed_seats), 0) AS tickets_sold
                            FROM scoped_bookings
                            """,
                    baseParams.toArray()
            );

            BigDecimal grossRevenue = scale2((BigDecimal) finTotals.get("gross_revenue"));
            BigDecimal refundedAmount = scale2((BigDecimal) finTotals.get("refunded_amount"));
            BigDecimal netRevenue = grossRevenue.subtract(refundedAmount).setScale(2, RoundingMode.HALF_UP);
            long bookingsCount = ((Number) finTotals.get("bookings_count")).longValue();
            long cancelledCount = ((Number) finTotals.get("cancelled_bookings_count")).longValue();
            long ticketsSold = ((Number) finTotals.get("tickets_sold")).longValue();

            List<Object> trendParams = new ArrayList<>(baseParams);
            trendParams.add(window.zoneId().getId());
            List<DailyTrendDto> dailyTrend = jdbcTemplate.query(
                    DASHBOARD_FINANCIAL_CTE_PREFIX + cityFilter + """
                            )
                            SELECT trend_day AS trend_date,
                                   COALESCE(SUM(gross_collected), 0.00) AS gross_revenue,
                                   COALESCE(SUM(processed_refunds), 0.00) AS refunded_amount,
                                   COUNT(*) FILTER (WHERE status = 'CONFIRMED') AS confirmed_count
                            FROM (
                                SELECT (created_at AT TIME ZONE ?)::date AS trend_day,
                                       gross_collected,
                                       processed_refunds,
                                       status
                                FROM scoped_bookings
                            ) zoned_bookings
                            GROUP BY trend_day
                            ORDER BY trend_day ASC
                            """,
                    (rs, rowNum) -> {
                        BigDecimal dayGross = scale2(rs.getBigDecimal("gross_revenue"));
                        BigDecimal dayRef = scale2(rs.getBigDecimal("refunded_amount"));
                        BigDecimal dayNet = dayGross.subtract(dayRef).setScale(2, RoundingMode.HALF_UP);
                        return new DailyTrendDto(
                                rs.getObject("trend_date", LocalDate.class),
                                dayNet,
                                dayGross,
                                dayRef,
                                rs.getLong("confirmed_count")
                        );
                    },
                    trendParams.toArray()
            );

            List<TopMovieRevenueDto> topMovies = jdbcTemplate.query(
                    DASHBOARD_FINANCIAL_CTE_PREFIX + cityFilter + """
                            )
                            SELECT movie_id,
                                   movie_title,
                                   COUNT(*) FILTER (WHERE status = 'CONFIRMED') AS bookings_count,
                                   COALESCE(SUM(gross_collected), 0.00) AS gross_revenue,
                                   COALESCE(SUM(processed_refunds), 0.00) AS refunded_amount,
                                   COALESCE(SUM(gross_collected - processed_refunds), 0.00) AS net_revenue
                            FROM scoped_bookings
                            WHERE status IN ('CONFIRMED', 'CANCELLED')
                            GROUP BY movie_id, movie_title
                            HAVING COUNT(*) FILTER (WHERE status = 'CONFIRMED') > 0
                                OR COALESCE(SUM(gross_collected), 0.00) > 0
                                OR COALESCE(SUM(processed_refunds), 0.00) > 0
                            ORDER BY net_revenue DESC, bookings_count DESC, movie_id ASC
                            LIMIT 5
                            """,
                    (rs, rowNum) -> new TopMovieRevenueDto(
                            rs.getLong("movie_id"),
                            rs.getString("movie_title"),
                            rs.getLong("bookings_count"),
                            scale2(rs.getBigDecimal("gross_revenue")),
                            scale2(rs.getBigDecimal("refunded_amount")),
                            scale2(rs.getBigDecimal("net_revenue"))
                    ),
                    baseParams.toArray()
            );

            List<Object> occParams = new ArrayList<>();
            occParams.add(window.from());
            occParams.add(window.to());
            if (cityId != null) {
                occParams.add(cityId);
            }
            Map<String, Object> occKpi = jdbcTemplate.queryForMap(
                    SHOWS_OCCUPANCY_KPI_SQL + cityFilter,
                    occParams.toArray()
            );
            long activeShows = ((Number) occKpi.get("active_shows")).longValue();
            long bookedSeats = ((Number) occKpi.get("booked_seats")).longValue();
            long totalSeats = ((Number) occKpi.get("total_seats")).longValue();
            BigDecimal occupancyPercent = computeOccupancyPercent(bookedSeats, totalSeats);

            Long activeMoviesObj = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM public.movies WHERE is_active = TRUE",
                    Long.class
            );
            long activeMovies = activeMoviesObj == null ? 0L : activeMoviesObj;

            return new DashboardStatsDto(
                    window.from(),
                    window.to(),
                    cityId,
                    grossRevenue,
                    refundedAmount,
                    netRevenue,
                    bookingsCount,
                    cancelledCount,
                    ticketsSold,
                    occupancyPercent,
                    activeShows,
                    activeMovies,
                    dailyTrend,
                    topMovies
            );
        });
    }

    public ShowsRevenueReportDto getShowsRevenueReport(LocalDate from, LocalDate to, Long cityId) {
        validateOptionalCityId(cityId);
        return readOnlyTx.execute(txStatus -> {
            DateWindow window = resolveDateWindow(from, to, cityId);
            List<Object> params = new ArrayList<>();
            params.add(window.from());
            params.add(window.to());
            StringBuilder sql = new StringBuilder(SHOWS_REVENUE_CTE);
            if (cityId != null) {
                sql.append(" AND c.id = ?");
                params.add(cityId);
            }
            sql.append(" ORDER BY net_collected DESC, sh.start_at ASC, sh.id ASC");

            record RawShowRow(
                    long showId,
                    long movieId,
                    String movieTitle,
                    long theaterId,
                    String theaterName,
                    String cityName,
                    String screenName,
                    String formatCode,
                    String languageCode,
                    Instant startAt,
                    String showStatus,
                    long confirmedBookings,
                    long cancelledPaidBookings,
                    long ticketsSold,
                    BigDecimal grossCollected,
                    BigDecimal processedRefunds,
                    BigDecimal pendingRefunds,
                    long failedRefundAttempts,
                    BigDecimal netCollected
            ) {
            }

            List<RawShowRow> rawRows = jdbcTemplate.query(
                    sql.toString(),
                    (rs, rowNum) -> new RawShowRow(
                            rs.getLong("show_id"),
                            rs.getLong("movie_id"),
                            rs.getString("movie_title"),
                            rs.getLong("theater_id"),
                            rs.getString("theater_name"),
                            rs.getString("city_name"),
                            rs.getString("screen_name"),
                            rs.getString("format_code"),
                            rs.getString("language_code"),
                            rs.getTimestamp("start_at").toInstant(),
                            rs.getString("show_status"),
                            rs.getLong("confirmed_bookings"),
                            rs.getLong("cancelled_paid_bookings"),
                            rs.getLong("tickets_sold"),
                            scale2(rs.getBigDecimal("gross_collected")),
                            scale2(rs.getBigDecimal("processed_refunds")),
                            scale2(rs.getBigDecimal("pending_refunds")),
                            rs.getLong("failed_refund_attempts"),
                            scale2(rs.getBigDecimal("net_collected"))
                    ),
                    params.toArray()
            );

            // Section 8.6 Query 3: Average net revenue across non-cancelled (SCHEDULED/COMPLETED) shows
            BigDecimal nonCancelledSum = ZERO;
            long nonCancelledCount = 0;
            BigDecimal totalGross = ZERO;
            BigDecimal totalRefunds = ZERO;
            BigDecimal totalNet = ZERO;
            long totalBookings = 0;
            long totalTickets = 0;

            for (RawShowRow r : rawRows) {
                if ("SCHEDULED".equals(r.showStatus()) || "COMPLETED".equals(r.showStatus())) {
                    nonCancelledSum = nonCancelledSum.add(r.netCollected());
                    nonCancelledCount++;
                }
                totalGross = totalGross.add(r.grossCollected());
                totalRefunds = totalRefunds.add(r.processedRefunds());
                totalNet = totalNet.add(r.netCollected());
                totalBookings += r.confirmedBookings();
                totalTickets += r.ticketsSold();
            }

            BigDecimal avgNet = nonCancelledCount == 0
                    ? ZERO
                    : nonCancelledSum.divide(BigDecimal.valueOf(nonCancelledCount), 2, RoundingMode.HALF_UP);

            List<ShowRevenueRowDto> rows = rawRows.stream()
                    .map(r -> new ShowRevenueRowDto(
                            r.showId(),
                            r.movieId(),
                            r.movieTitle(),
                            r.theaterId(),
                            r.theaterName(),
                            r.cityName(),
                            r.screenName(),
                            r.formatCode(),
                            r.languageCode(),
                            r.startAt(),
                            r.showStatus(),
                            r.confirmedBookings(),
                            r.cancelledPaidBookings(),
                            r.ticketsSold(),
                            r.grossCollected(),
                            r.processedRefunds(),
                            r.pendingRefunds(),
                            r.failedRefundAttempts(),
                            r.netCollected(),
                            ("SCHEDULED".equals(r.showStatus()) || "COMPLETED".equals(r.showStatus()))
                                    && r.netCollected().compareTo(avgNet) > 0
                    ))
                    .toList();

            return new ShowsRevenueReportDto(
                    window.from(),
                    window.to(),
                    cityId,
                    avgNet,
                    totalGross.setScale(2, RoundingMode.HALF_UP),
                    totalRefunds.setScale(2, RoundingMode.HALF_UP),
                    totalNet.setScale(2, RoundingMode.HALF_UP),
                    totalBookings,
                    totalTickets,
                    rows
            );
        });
    }

    public OccupancyReportDto getOccupancyReport(LocalDate from, LocalDate to, Long cityId) {
        validateOptionalCityId(cityId);
        return readOnlyTx.execute(txStatus -> {
            DateWindow window = resolveDateWindow(from, to, cityId);
            List<Object> params = new ArrayList<>();
            params.add(window.from());
            params.add(window.to());
            StringBuilder sql = new StringBuilder(OCCUPANCY_REPORT_SQL);
            if (cityId != null) {
                sql.append(" AND c.id = ?");
                params.add(cityId);
            }
            sql.append(" ORDER BY sh.start_at ASC, sh.id ASC");

            List<ShowOccupancyRowDto> rows = jdbcTemplate.query(
                    sql.toString(),
                    (rs, rowNum) -> {
                        long totalSeats = rs.getLong("total_seats");
                        long bookedSeats = rs.getLong("booked_seats");
                        return new ShowOccupancyRowDto(
                                rs.getLong("show_id"),
                                rs.getLong("movie_id"),
                                rs.getString("movie_title"),
                                rs.getLong("theater_id"),
                                rs.getString("theater_name"),
                                rs.getString("city_name"),
                                rs.getString("screen_name"),
                                rs.getTimestamp("start_at").toInstant(),
                                rs.getString("show_status"),
                                totalSeats,
                                bookedSeats,
                                rs.getLong("held_seats"),
                                rs.getLong("available_seats"),
                                computeOccupancyPercent(bookedSeats, totalSeats)
                        );
                    },
                    params.toArray()
            );

            long sumCap = 0;
            long sumBooked = 0;
            long sumHeld = 0;
            long sumAvail = 0;
            for (ShowOccupancyRowDto row : rows) {
                sumCap += row.totalSeats();
                sumBooked += row.bookedSeats();
                sumHeld += row.heldSeats();
                sumAvail += row.availableSeats();
            }

            return new OccupancyReportDto(
                    window.from(),
                    window.to(),
                    cityId,
                    rows.size(),
                    sumCap,
                    sumBooked,
                    sumHeld,
                    sumAvail,
                    computeOccupancyPercent(sumBooked, sumCap),
                    rows
            );
        });
    }

    public CsvExportResult exportReportCsv(LocalDate from, LocalDate to, Long cityId, String typeParam) {
        validateOptionalCityId(cityId);
        ExportReportType exportType = parseExportType(typeParam);

        return readOnlyTx.execute(txStatus -> {
            DateWindow window = resolveDateWindow(from, to, cityId);
            String dateSuffix = window.from() + "_to_" + window.to();

            return switch (exportType) {
                case SHOWS_REVENUE -> {
                    ShowsRevenueReportDto report = getShowsRevenueReport(window.from(), window.to(), cityId);
                    List<String> headers = List.of(
                            "show_id", "movie_title", "theater_name", "city_name", "screen_name",
                            "format", "language", "start_at_utc", "show_status",
                            "confirmed_bookings", "cancelled_paid_bookings", "tickets_sold",
                            "gross_collected", "processed_refunds", "pending_refunds",
                            "failed_refund_attempts", "net_collected", "above_average"
                    );
                    List<List<String>> rows = report.shows().stream()
                            .map(r -> List.of(
                                    String.valueOf(r.showId()),
                                    CsvExportWriter.formatText(r.movieTitle()),
                                    CsvExportWriter.formatText(r.theaterName()),
                                    CsvExportWriter.formatText(r.cityName()),
                                    CsvExportWriter.formatText(r.screenName()),
                                    CsvExportWriter.formatText(r.formatCode()),
                                    CsvExportWriter.formatText(r.languageCode()),
                                    r.startAt().toString(),
                                    r.showStatus(),
                                    String.valueOf(r.confirmedBookings()),
                                    String.valueOf(r.cancelledPaidBookings()),
                                    String.valueOf(r.ticketsSold()),
                                    CsvExportWriter.formatDecimal(r.grossCollected()),
                                    CsvExportWriter.formatDecimal(r.processedRefunds()),
                                    CsvExportWriter.formatDecimal(r.pendingRefunds()),
                                    String.valueOf(r.failedRefundAttempts()),
                                    CsvExportWriter.formatDecimal(r.netCollected()),
                                    String.valueOf(r.aboveAverageNetRevenue())
                            ))
                            .toList();
                    yield new CsvExportResult(
                            "cinepulse-shows-revenue-" + dateSuffix + ".csv",
                            CsvExportWriter.writeCsv(headers, rows)
                    );
                }
                case OCCUPANCY -> {
                    OccupancyReportDto report = getOccupancyReport(window.from(), window.to(), cityId);
                    List<String> headers = List.of(
                            "show_id", "movie_title", "theater_name", "city_name", "screen_name",
                            "start_at_utc", "show_status", "total_seats", "booked_seats",
                            "held_seats", "available_seats", "occupancy_percent"
                    );
                    List<List<String>> rows = report.shows().stream()
                            .map(r -> List.of(
                                    String.valueOf(r.showId()),
                                    CsvExportWriter.formatText(r.movieTitle()),
                                    CsvExportWriter.formatText(r.theaterName()),
                                    CsvExportWriter.formatText(r.cityName()),
                                    CsvExportWriter.formatText(r.screenName()),
                                    r.startAt().toString(),
                                    r.showStatus(),
                                    String.valueOf(r.totalSeats()),
                                    String.valueOf(r.bookedSeats()),
                                    String.valueOf(r.heldSeats()),
                                    String.valueOf(r.availableSeats()),
                                    CsvExportWriter.formatDecimal(r.occupancyPercent())
                            ))
                            .toList();
                    yield new CsvExportResult(
                            "cinepulse-occupancy-" + dateSuffix + ".csv",
                            CsvExportWriter.writeCsv(headers, rows)
                    );
                }
                case MOVIES_REVENUE -> {
                    List<Object> params = new ArrayList<>();
                    params.add(window.from());
                    params.add(window.to());
                    StringBuilder sql = new StringBuilder(MOVIES_REVENUE_REPORT_SQL);
                    if (cityId != null) {
                        sql.append(" AND t.city_id = ?");
                        params.add(cityId);
                    }
                    sql.append(" GROUP BY m.id, m.title ORDER BY net_collected DESC, m.id ASC");

                    List<List<String>> rows = jdbcTemplate.query(
                            sql.toString(),
                            (rs, rowNum) -> List.of(
                                    String.valueOf(rs.getLong("movie_id")),
                                    CsvExportWriter.formatText(rs.getString("movie_title")),
                                    String.valueOf(rs.getLong("confirmed_bookings")),
                                    String.valueOf(rs.getLong("cancelled_paid_bookings")),
                                    CsvExportWriter.formatDecimal(rs.getBigDecimal("gross_collected")),
                                    CsvExportWriter.formatDecimal(rs.getBigDecimal("processed_refunds")),
                                    CsvExportWriter.formatDecimal(rs.getBigDecimal("pending_refunds")),
                                    String.valueOf(rs.getLong("failed_refund_attempts")),
                                    CsvExportWriter.formatDecimal(rs.getBigDecimal("net_collected"))
                            ),
                            params.toArray()
                    );
                    List<String> headers = List.of(
                            "movie_id", "movie_title", "confirmed_bookings", "cancelled_paid_bookings",
                            "gross_collected", "processed_refunds", "initiated_refunds",
                            "failed_refund_attempts", "net_collected"
                    );
                    yield new CsvExportResult(
                            "cinepulse-movies-revenue-" + dateSuffix + ".csv",
                            CsvExportWriter.writeCsv(headers, rows)
                    );
                }
            };
        });
    }

    private DateWindow resolveDateWindow(LocalDate from, LocalDate to, Long cityId) {
        ZoneId effectiveZone = DEFAULT_ZONE;
        if (cityId != null) {
            String tzName = jdbcTemplate.queryForObject(RESOLVE_CITY_TIMEZONE_SQL, String.class, cityId);
            if (StringUtils.hasText(tzName)) {
                effectiveZone = ZoneId.of(tzName);
            }
        }

        LocalDate resolvedTo = to != null ? to : (from != null ? from.plusDays(DEFAULT_RANGE_DAYS - 1L) : LocalDate.now(effectiveZone));
        LocalDate resolvedFrom = from != null ? from : resolvedTo.minusDays(DEFAULT_RANGE_DAYS - 1L);

        if (resolvedFrom.isAfter(resolvedTo)) {
            throw new BadRequestException("INVALID_DATE_RANGE", "from date must not be after to date");
        }
        long inclusiveDays = ChronoUnit.DAYS.between(resolvedFrom, resolvedTo) + 1;
        if (inclusiveDays > MAX_DATE_RANGE_DAYS) {
            throw new BadRequestException(
                    "DATE_RANGE_TOO_LARGE",
                    "Date range must not exceed " + MAX_DATE_RANGE_DAYS + " days"
            );
        }

        Instant startInclusive = resolvedFrom.atStartOfDay(effectiveZone).toInstant();
        Instant endExclusive = resolvedTo.plusDays(1).atStartOfDay(effectiveZone).toInstant();
        return new DateWindow(resolvedFrom, resolvedTo, effectiveZone, startInclusive, endExclusive);
    }

    private static void validateOptionalCityId(Long cityId) {
        if (cityId != null && cityId <= 0) {
            throw new BadRequestException("INVALID_CITY_ID", "cityId must be positive");
        }
    }

    private static ExportReportType parseExportType(String typeParam) {
        if (!StringUtils.hasText(typeParam)) {
            return ExportReportType.SHOWS_REVENUE;
        }
        try {
            return ExportReportType.valueOf(typeParam.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(
                    "INVALID_REPORT_TYPE",
                    "reportType/type must be SHOWS_REVENUE, OCCUPANCY, or MOVIES_REVENUE"
            );
        }
    }

    private static BigDecimal computeOccupancyPercent(long bookedSeats, long totalSeats) {
        if (totalSeats <= 0) {
            return ZERO;
        }
        return BigDecimal.valueOf(bookedSeats)
                .multiply(new BigDecimal("100.00"))
                .divide(BigDecimal.valueOf(totalSeats), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal scale2(BigDecimal val) {
        return val == null ? ZERO : val.setScale(2, RoundingMode.HALF_UP);
    }
}
