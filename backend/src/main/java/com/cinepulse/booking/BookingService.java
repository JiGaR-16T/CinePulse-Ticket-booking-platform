package com.cinepulse.booking;

import com.cinepulse.booking.BookingDtos.CancelHoldResponse;
import com.cinepulse.booking.BookingDtos.HoldRequest;
import com.cinepulse.booking.BookingDtos.HoldResponse;
import com.cinepulse.booking.BookingDtos.HoldSeatDto;
import com.cinepulse.booking.RedisSeatLockService.LockAcquisitionResult;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.IdempotencyKeyValidator;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.common.RateLimiter;
import com.cinepulse.common.RedisKeys;
import com.cinepulse.common.StripePaymentEvents.CancelPendingStripeIntentsEvent;
import com.cinepulse.config.AppProperties;
import com.cinepulse.pricing.PricingService;
import com.cinepulse.show.Show;
import com.cinepulse.show.ShowSeat;
import com.cinepulse.show.ShowSeatRepository;
import com.cinepulse.show.ShowSeatStatus;
import com.cinepulse.show.ShowService;
import com.cinepulse.user.User;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Authoritative booking hold service implementing Section 9.2 global lock ordering,
 * Redis fast-path coordination with degraded PostgreSQL fallback, stale-hold reclamation,
 * server-side {@link BigDecimal} pricing, and idempotent replay semantics.
 */
@Service
@Profile("!foundation-smoke")
public class BookingService {

    private static final String INSERT_BOOKING_SEAT_SQL = """
            INSERT INTO public.booking_seats (
                booking_id, show_id, seat_id, seat_price, seat_number_snapshot, seat_category_snapshot
            ) VALUES (?, ?, ?, ?, ?, ?)
            """;
    private static final String PENDING_STRIPE_INTENTS_SQL = """
            SELECT external_payment_id, checkout_url
            FROM public.payments
            WHERE booking_id = ?
              AND provider_code = 'STRIPE'
              AND payment_status = 'PENDING'
            """;

    private static final DateTimeFormatter REF_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final char[] REF_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int REF_SUFFIX_LEN = 6;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final ShowSeatRepository showSeatRepository;
    private final ShowService showService;
    private final PricingService pricingService;
    private final RedisSeatLockService redisSeatLockService;
    private final IdempotencyKeyValidator idempotencyKeyValidator;
    private final RateLimiter rateLimiter;
    private final AppProperties appProperties;
    private final EntityManager entityManager;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate readCommittedTx;
    private final TransactionTemplate readOnlyTx;

    public BookingService(
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            ShowSeatRepository showSeatRepository,
            ShowService showService,
            PricingService pricingService,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            RateLimiter rateLimiter,
            AppProperties appProperties,
            EntityManager entityManager,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager
    ) {
        this(bookingRepository, bookingSeatRepository, bookingStatusHistoryRepository,
                showSeatRepository, showService, pricingService, redisSeatLockService,
                idempotencyKeyValidator, rateLimiter, appProperties, entityManager,
                jdbcTemplate, transactionManager, null);
    }

    @Autowired
    public BookingService(
            BookingRepository bookingRepository,
            BookingSeatRepository bookingSeatRepository,
            BookingStatusHistoryRepository bookingStatusHistoryRepository,
            ShowSeatRepository showSeatRepository,
            ShowService showService,
            PricingService pricingService,
            RedisSeatLockService redisSeatLockService,
            IdempotencyKeyValidator idempotencyKeyValidator,
            RateLimiter rateLimiter,
            AppProperties appProperties,
            EntityManager entityManager,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher eventPublisher
    ) {
        this.bookingRepository = bookingRepository;
        this.bookingSeatRepository = bookingSeatRepository;
        this.bookingStatusHistoryRepository = bookingStatusHistoryRepository;
        this.showSeatRepository = showSeatRepository;
        this.showService = showService;
        this.pricingService = pricingService;
        this.redisSeatLockService = redisSeatLockService;
        this.idempotencyKeyValidator = idempotencyKeyValidator;
        this.rateLimiter = rateLimiter;
        this.appProperties = appProperties;
        this.entityManager = entityManager;
        this.jdbcTemplate = jdbcTemplate;
        this.eventPublisher = eventPublisher;

        this.readCommittedTx = new TransactionTemplate(transactionManager);
        this.readCommittedTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnlyTx.setReadOnly(true);
    }

    public record HoldCreationResult(boolean created, HoldResponse response) {
    }

    private record StaleSeatRedisKey(long showId, long seatId, long userId, UUID idempotencyKey) {
    }

    private record HoldTxOutcome(HoldResponse response, List<StaleSeatRedisKey> staleSeatsToCleanInRedis) {
    }

    private record CancelHoldTxOutcome(
            long bookingId,
            long showId,
            long userId,
            UUID idempotencyKey,
            List<Long> releasedSeatIds,
            List<String> pendingStripeIntentIds
    ) {
    }

    /**
     * Atomically creates a 10-minute seat hold (or returns an idempotent replay for the same
     * caller + show while the existing hold remains active).
     */
    public HoldCreationResult createHold(long userId, String idempotencyKeyHeader, HoldRequest request) {
        UUID idempotencyKey = idempotencyKeyValidator.requireUuid(idempotencyKeyHeader);
        if (request == null || request.showId() == null || request.showId() <= 0) {
            throw new BadRequestException("INVALID_SHOW_ID", "showId must be positive");
        }
        List<Long> sortedSeatIds = validateAndSortSeatIds(request.seatIds());

        rateLimiter.check("hold", String.valueOf(userId), appProperties.booking().holdRateLimitPerMinute());
        redisSeatLockService.shedIfDegradedAndPoolSaturated();

        long showId = request.showId();
        HoldResponse replay = findIdempotentReplay(idempotencyKey, userId, showId);
        if (replay != null) {
            return new HoldCreationResult(false, replay);
        }

        // Validate show status/start time/active venue and ensure all requested seatIds belong to the show
        showService.requireBookableShow(showId);
        long existingCount = showSeatRepository.countByShowIdAndSeatIds(showId, sortedSeatIds);
        if (existingCount != sortedSeatIds.size()) {
            throw new BadRequestException(
                    "INVALID_SEAT_SELECTION",
                    "One or more selected seats do not belong to show " + showId
            );
        }

        // Acquire Redis fast-path locks OUTSIDE any PostgreSQL transaction
        LockAcquisitionResult lockResult;
        try {
            lockResult = redisSeatLockService.acquireAll(userId, idempotencyKey, showId, sortedSeatIds);
        } catch (ConflictException conflictEx) {
            HoldResponse concurrentReplay = findIdempotentReplay(idempotencyKey, userId, showId);
            if (concurrentReplay != null) {
                return new HoldCreationResult(false, concurrentReplay);
            }
            throw conflictEx;
        }

        // Execute authoritative PostgreSQL READ COMMITTED transaction, cleaning up caller's Redis locks on failure
        try {
            HoldTxOutcome txOutcome = readCommittedTx.execute(status ->
                    createHoldInTransaction(userId, idempotencyKey, showId, sortedSeatIds)
            );
            if (txOutcome != null && !txOutcome.staleSeatsToCleanInRedis().isEmpty()) {
                for (StaleSeatRedisKey stale : txOutcome.staleSeatsToCleanInRedis()) {
                    redisSeatLockService.compareAndDeleteQuietly(
                            RedisKeys.holdSeat(stale.showId(), stale.seatId()),
                            RedisKeys.holdValue(stale.userId(), stale.idempotencyKey())
                    );
                }
            }
            return new HoldCreationResult(true, txOutcome.response());
        } catch (DataIntegrityViolationException ex) {
            if (isIdempotencyKeyUniqueViolation(ex)) {
                try {
                    HoldResponse concurrentReplay = findIdempotentReplay(idempotencyKey, userId, showId);
                    if (concurrentReplay != null) {
                        return new HoldCreationResult(false, concurrentReplay);
                    }
                } catch (RuntimeException replayEx) {
                    redisSeatLockService.releaseAll(lockResult);
                    throw replayEx;
                }
            }
            redisSeatLockService.releaseAll(lockResult);
            throw ex;
        } catch (RuntimeException ex) {
            redisSeatLockService.releaseAll(lockResult);
            throw ex;
        }
    }

    /**
     * Releases an active or unswept expired {@code HOLD} booking owned by {@code userId},
     * following the global lock order ({@code bookings} -> ascending {@code show_seats}) and running
     * ownership-verified Lua compare-and-delete post-commit.
     */
    public CancelHoldResponse cancelHold(long userId, long bookingId) {
        if (bookingId <= 0) {
            throw new BadRequestException("INVALID_BOOKING_ID", "bookingId must be positive");
        }

        CancelHoldTxOutcome outcome = readCommittedTx.execute(status ->
                cancelHoldInTransaction(userId, bookingId)
        );
        if (outcome == null) {
            throw new IllegalStateException("Cancel-hold transaction returned null");
        }

        String token = RedisKeys.holdValue(outcome.userId(), outcome.idempotencyKey());
        for (Long seatId : outcome.releasedSeatIds()) {
            redisSeatLockService.compareAndDeleteQuietly(RedisKeys.holdSeat(outcome.showId(), seatId), token);
        }
        if (eventPublisher != null && !outcome.pendingStripeIntentIds().isEmpty()) {
            eventPublisher.publishEvent(new CancelPendingStripeIntentsEvent(outcome.pendingStripeIntentIds()));
        }
        return new CancelHoldResponse(outcome.bookingId(), BookingStatus.CANCELLED);
    }

    private List<Long> validateAndSortSeatIds(List<Long> rawSeatIds) {
        if (rawSeatIds == null || rawSeatIds.isEmpty()) {
            throw new BadRequestException("EMPTY_SEAT_SELECTION", "At least one seatId must be selected");
        }
        TreeSet<Long> sortedUnique = new TreeSet<>();
        for (Long seatId : rawSeatIds) {
            if (seatId == null || seatId <= 0) {
                throw new BadRequestException("INVALID_SEAT_SELECTION", "All seatIds must be positive integers");
            }
            if (!sortedUnique.add(seatId)) {
                throw new BadRequestException("DUPLICATE_SEAT_SELECTION", "Duplicate seatId in request: " + seatId);
            }
        }
        int maxSeats = appProperties.booking().maxSeatsPerBooking();
        if (sortedUnique.size() > maxSeats) {
            throw new BadRequestException(
                    "SEAT_LIMIT_EXCEEDED",
                    "A maximum of " + maxSeats + " seats can be held in a single request"
            );
        }
        return List.copyOf(sortedUnique);
    }

    private HoldResponse findIdempotentReplay(UUID idempotencyKey, long userId, long showId) {
        return readOnlyTx.execute(status -> {
            Optional<Booking> optBooking = bookingRepository.findByIdempotencyKeyWithRelations(idempotencyKey);
            if (optBooking.isEmpty()) {
                return null;
            }
            Booking existing = optBooking.get();
            if (!existing.getUser().getId().equals(userId) || !existing.getShow().getId().equals(showId)) {
                throw new ConflictException(
                        "IDEMPOTENCY_KEY_REUSED",
                        "Idempotency-Key was already used for a different user or show"
                );
            }
            Instant dbNow = bookingRepository.selectDbNow();
            if (existing.getStatus() != BookingStatus.HOLD
                    || existing.getHoldExpiresAt() == null
                    || !existing.getHoldExpiresAt().isAfter(dbNow)) {
                throw new ConflictException(
                        "HOLD_NO_LONGER_ACTIVE",
                        "Existing seat hold for this Idempotency-Key is expired or no longer active"
                );
            }
            List<BookingSeat> seats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(existing.getId());
            return toHoldResponse(existing, seats, dbNow);
        });
    }

    private HoldTxOutcome createHoldInTransaction(
            long userId,
            UUID idempotencyKey,
            long showId,
            List<Long> sortedSeatIds
    ) {
        Instant dbNow = bookingRepository.selectDbNow();
        Show showEntity = entityManager.createQuery(
                        "SELECT s FROM Show s JOIN FETCH s.screen sc JOIN FETCH sc.theater WHERE s.id = :showId",
                        Show.class
                )
                .setParameter("showId", showId)
                .getResultStream()
                .findFirst()
                .orElse(null);
        if (showEntity != null && showEntity.getStatus() != com.cinepulse.show.ShowStatus.SCHEDULED) {
            throw new ConflictException("SHOW_CANCELLED", "Show is no longer available for booking");
        }
        if (showEntity != null) {
            if (!showEntity.getStartAt().isAfter(dbNow)) {
                throw new ConflictException("SHOW_ALREADY_STARTED", "Showtime has already started");
            }
            java.time.ZoneId theaterZone = java.time.ZoneId.of(showEntity.getScreen().getTheater().getTimezone());
            java.time.LocalDate todayLocal = dbNow.atZone(theaterZone).toLocalDate();
            java.time.LocalDate showDate = showEntity.getStartAt().atZone(theaterZone).toLocalDate();
            int advanceDays = Math.max(1, appProperties.booking().effectiveAdvanceBookingDays());
            if (showDate.isAfter(todayLocal.plusDays(advanceDays - 1L))) {
                throw new ConflictException(
                        "SHOW_OUTSIDE_BOOKING_WINDOW",
                        "Showtime is outside the " + advanceDays + "-day advance booking window"
                );
            }
        }

        // 1. Unlocked candidate lookup for expired HOLD bookings touching any requested seat
        List<Long> candidateStaleIds =
                bookingRepository.findCandidateExpiredHoldBookingIds(showId, sortedSeatIds, dbNow);

        List<Booking> staleBookingsToExpire = List.of();
        Map<Long, List<BookingSeat>> staleSeatsByBooking = Map.of();
        Set<Long> unionSeatIds = new TreeSet<>(sortedSeatIds);

        // 2. Lock candidate stale bookings FIRST in bookings.id ASC order & revalidate expiration
        if (!candidateStaleIds.isEmpty()) {
            List<Booking> lockedCandidates = bookingRepository.findAllByIdInOrderByIdAscForUpdate(candidateStaleIds);
            List<Booking> validStale = new ArrayList<>();
            List<Long> validStaleIds = new ArrayList<>();
            for (Booking candidate : lockedCandidates) {
                if (candidate.getStatus() == BookingStatus.HOLD
                        && candidate.getHoldExpiresAt() != null
                        && !candidate.getHoldExpiresAt().isAfter(dbNow)) {
                    validStale.add(candidate);
                    validStaleIds.add(candidate.getId());
                }
            }
            if (!validStale.isEmpty()) {
                staleBookingsToExpire = validStale;
                List<BookingSeat> allStaleBookingSeats =
                        bookingSeatRepository.findAllByBookingIdsOrderBySeatIdAsc(validStaleIds);
                Map<Long, List<BookingSeat>> grouped = new LinkedHashMap<>();
                for (BookingSeat bs : allStaleBookingSeats) {
                    grouped.computeIfAbsent(bs.getId().getBookingId(), k -> new ArrayList<>()).add(bs);
                    unionSeatIds.add(bs.getId().getSeatId());
                }
                staleSeatsByBooking = grouped;
            }
        }

        // 3. Lock union of stale + requested show_seats in ascending (show_id, seat_id) order FOR UPDATE
        List<ShowSeat> lockedUnionSeats =
                showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, unionSeatIds);
        Map<Long, ShowSeat> lockedSeatMap = new HashMap<>(lockedUnionSeats.size());
        for (ShowSeat ss : lockedUnionSeats) {
            lockedSeatMap.put(ss.getSeat().getId(), ss);
        }

        // 4. Expire stale bookings, append booking_status_history, and release owned stale seats
        Set<Long> reclaimedShowSeatIds = new HashSet<>();
        Set<Long> requestedSeatSet = Set.copyOf(sortedSeatIds);
        List<StaleSeatRedisKey> postCommitRedisCleanups = new ArrayList<>();

        if (!staleBookingsToExpire.isEmpty()) {
            List<Long> staleShowSeatIdsToRelease = new ArrayList<>();
            List<BookingStatusHistory> staleHistoryRows = new ArrayList<>(staleBookingsToExpire.size());

            for (Booking staleBooking : staleBookingsToExpire) {
                long staleUserId = staleBooking.getUser().getId();
                List<BookingSeat> staleSeats = staleSeatsByBooking.getOrDefault(staleBooking.getId(), List.of());
                for (BookingSeat bs : staleSeats) {
                    long seatId = bs.getId().getSeatId();
                    ShowSeat ss = lockedSeatMap.get(seatId);
                    if (ss != null
                            && ss.getStatus() == ShowSeatStatus.HOLD
                            && Objects.equals(ss.getHeldByUserId(), staleUserId)) {
                        staleShowSeatIdsToRelease.add(ss.getId());
                        reclaimedShowSeatIds.add(ss.getId());
                        if (!requestedSeatSet.contains(seatId)) {
                            postCommitRedisCleanups.add(new StaleSeatRedisKey(
                                    showId, seatId, staleUserId, staleBooking.getIdempotencyKey()
                            ));
                        }
                    }
                }
                staleBooking.markExpired();
                staleHistoryRows.add(new BookingStatusHistory(
                        staleBooking,
                        BookingStatus.HOLD.name(),
                        BookingStatus.EXPIRED.name(),
                        "Expired hold reclaimed by new booking hold",
                        dbNow
                ));
            }

            if (!staleShowSeatIdsToRelease.isEmpty()) {
                showSeatRepository.releaseHeldShowSeatsByIds(staleShowSeatIdsToRelease);
            }
            bookingStatusHistoryRepository.saveAll(staleHistoryRows);
        }

        // 5. Verify all requested seats exist and are currently AVAILABLE (or reclaimed above)
        List<ShowSeat> targetShowSeats = new ArrayList<>(sortedSeatIds.size());
        List<BigDecimal> frozenPrices = new ArrayList<>(sortedSeatIds.size());
        for (Long seatId : sortedSeatIds) {
            ShowSeat ss = lockedSeatMap.get(seatId);
            if (ss == null) {
                throw new BadRequestException("INVALID_SEAT_SELECTION", "Seat " + seatId + " does not belong to show");
            }
            boolean isAvailableOrReclaimed = ss.getStatus() == ShowSeatStatus.AVAILABLE
                    || reclaimedShowSeatIds.contains(ss.getId());
            if (!isAvailableOrReclaimed) {
                throw new ConflictException(
                        "SEAT_UNAVAILABLE",
                        "Seat " + ss.getSeat().getSeatNumber() + " is currently held or booked for this show"
                );
            }
            targetShowSeats.add(ss);
            frozenPrices.add(ss.getPrice());
        }

        // 6. Server-side BigDecimal pricing matching chk_bk_total_math
        AppProperties.Booking bookingCfg = appProperties.booking();
        BigDecimal ticketSubtotal = pricingService.calculateSubtotal(frozenPrices);
        BigDecimal convenienceFee = pricingService.calculateConvenienceFee(
                ticketSubtotal,
                bookingCfg.convenienceFeeRate(),
                bookingCfg.convenienceFeeMaxInr()
        );
        BigDecimal discountAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalPrice = pricingService.calculateTotalPrice(ticketSubtotal, convenienceFee, discountAmount);

        Instant holdExpiresAt = dbNow.plus(bookingCfg.holdMinutes(), ChronoUnit.MINUTES);
        String bookingReference = generateBookingReference(dbNow);

        // 7. Insert Booking (HOLD), bulk-assign show_seats -> HOLD, batch-insert booking_seats, append history
        Booking newBooking = new Booking(
                bookingReference,
                entityManager.getReference(User.class, userId),
                entityManager.getReference(Show.class, showId),
                ticketSubtotal,
                convenienceFee,
                discountAmount,
                totalPrice,
                BookingStatus.HOLD,
                idempotencyKey,
                dbNow,
                holdExpiresAt
        );
        Booking savedBooking = bookingRepository.save(newBooking);

        int assignedCount = showSeatRepository.assignHoldForAvailableSeats(
                showId,
                sortedSeatIds,
                userId,
                holdExpiresAt
        );
        if (assignedCount != sortedSeatIds.size()) {
            throw new ConflictException(
                    "SEAT_UNAVAILABLE",
                    "Selected seats changed availability concurrently; please retry"
            );
        }

        jdbcTemplate.batchUpdate(
                INSERT_BOOKING_SEAT_SQL,
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(java.sql.PreparedStatement ps, int i) throws SQLException {
                        ShowSeat ss = targetShowSeats.get(i);
                        ps.setLong(1, savedBooking.getId());
                        ps.setLong(2, showId);
                        ps.setLong(3, ss.getSeat().getId());
                        ps.setBigDecimal(4, ss.getPrice());
                        ps.setString(5, ss.getSeat().getSeatNumber());
                        ps.setString(6, ss.getSeat().getSeatCategory().getName());
                    }

                    @Override
                    public int getBatchSize() {
                        return targetShowSeats.size();
                    }
                }
        );

        bookingStatusHistoryRepository.save(new BookingStatusHistory(
                savedBooking,
                null,
                BookingStatus.HOLD.name(),
                "10-minute seat hold acquired",
                dbNow
        ));

        List<HoldSeatDto> seatDtos = targetShowSeats.stream()
                .map(ss -> new HoldSeatDto(
                        ss.getSeat().getId(),
                        ss.getSeat().getSeatNumber(),
                        ss.getSeat().getSeatCategory().getName(),
                        ss.getPrice()
                ))
                .toList();

        HoldResponse response = new HoldResponse(
                savedBooking.getId(),
                savedBooking.getBookingReference(),
                showId,
                BookingStatus.HOLD,
                savedBooking.getCreatedAt(),
                savedBooking.getHoldExpiresAt(),
                dbNow,
                ticketSubtotal,
                convenienceFee,
                totalPrice,
                seatDtos
        );
        return new HoldTxOutcome(response, List.copyOf(postCommitRedisCleanups));
    }

    private CancelHoldTxOutcome cancelHoldInTransaction(long userId, long bookingId) {
        Instant dbNow = bookingRepository.selectDbNow();

        // 1. Lock booking FIRST
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking not found"));

        if (!booking.getUser().getId().equals(userId)) {
            throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
        }
        if (booking.getStatus() != BookingStatus.HOLD) {
            throw new ConflictException(
                    "BOOKING_NOT_IN_HOLD",
                    "Booking is in " + booking.getStatus() + " status and cannot release seats via cancel-hold"
            );
        }

        long showId = booking.getShow().getId();
        List<BookingSeat> bookingSeats = bookingSeatRepository.findAllByBookingIdOrderBySeatIdAsc(bookingId);
        List<Long> seatIds = bookingSeats.stream().map(bs -> bs.getId().getSeatId()).toList();

        List<Long> releasedSeatIds = new ArrayList<>();
        if (!seatIds.isEmpty()) {
            // 2. Lock associated show_seats in ascending (show_id, seat_id) order
            List<ShowSeat> lockedSeats =
                    showSeatRepository.findLockedForUpdateWithSeatAndCategory(showId, seatIds);
            List<Long> showSeatIdsToRelease = new ArrayList<>(lockedSeats.size());
            for (ShowSeat ss : lockedSeats) {
                if (ss.getStatus() == ShowSeatStatus.HOLD && Objects.equals(ss.getHeldByUserId(), userId)) {
                    showSeatIdsToRelease.add(ss.getId());
                    releasedSeatIds.add(ss.getSeat().getId());
                }
            }
            if (!showSeatIdsToRelease.isEmpty()) {
                showSeatRepository.releaseHeldShowSeatsByIds(showSeatIdsToRelease);
            }
        }

        booking.markCancelled(dbNow);
        bookingStatusHistoryRepository.save(new BookingStatusHistory(
                booking,
                BookingStatus.HOLD.name(),
                BookingStatus.CANCELLED.name(),
                "Customer cancelled seat hold",
                dbNow
        ));

        List<String> pendingStripeIntentIds = eventPublisher != null
                ? jdbcTemplate.query(
                        PENDING_STRIPE_INTENTS_SQL,
                        (rs, rowNum) -> {
                            String pi = rs.getString("external_payment_id");
                            if (pi != null && !pi.isBlank()) {
                                return pi;
                            }
                            String url = rs.getString("checkout_url");
                            if (url != null && url.contains("cs_")) {
                                int idx = url.indexOf("cs_");
                                int end = idx;
                                while (end < url.length() && (Character.isLetterOrDigit(url.charAt(end)) || url.charAt(end) == '_')) {
                                    end++;
                                }
                                return end > idx + 3 ? url.substring(idx, end) : null;
                            }
                            return null;
                        },
                        bookingId
                ).stream().filter(Objects::nonNull).toList()
                : List.of();

        return new CancelHoldTxOutcome(
                booking.getId(),
                showId,
                userId,
                booking.getIdempotencyKey(),
                List.copyOf(releasedSeatIds),
                List.copyOf(pendingStripeIntentIds)
        );
    }

    private static HoldResponse toHoldResponse(Booking booking, List<BookingSeat> bookingSeats, Instant serverTime) {
        List<HoldSeatDto> seatDtos = bookingSeats.stream()
                .map(bs -> new HoldSeatDto(
                        bs.getId().getSeatId(),
                        bs.getSeatNumberSnapshot(),
                        bs.getSeatCategorySnapshot(),
                        bs.getSeatPrice()
                ))
                .toList();
        return new HoldResponse(
                booking.getId(),
                booking.getBookingReference(),
                booking.getShow().getId(),
                booking.getStatus(),
                booking.getCreatedAt(),
                booking.getHoldExpiresAt(),
                serverTime,
                booking.getTicketSubtotal(),
                booking.getConvenienceFee(),
                booking.getTotalPrice(),
                seatDtos
        );
    }

    static String generateBookingReference(Instant now) {
        String datePart = REF_DATE_FORMAT.format(now);
        char[] suffix = new char[REF_SUFFIX_LEN];
        for (int i = 0; i < REF_SUFFIX_LEN; i++) {
            suffix[i] = REF_ALPHABET[SECURE_RANDOM.nextInt(REF_ALPHABET.length)];
        }
        return "CP-" + datePart + "-" + new String(suffix);
    }

    private static boolean isIdempotencyKeyUniqueViolation(Throwable root) {
        Throwable current = root;
        while (current != null) {
            if (current instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                String msg = sqlEx.getMessage();
                if (msg != null && msg.toLowerCase(Locale.ROOT).contains("idempotency_key")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }
}
