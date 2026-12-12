package com.cinepulse.food;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.ForbiddenException;
import com.cinepulse.common.NotFoundException;
import com.cinepulse.food.FoodDtos.BookingFoodOrderDto;
import com.cinepulse.food.FoodDtos.BookingFoodOrderItemDto;
import com.cinepulse.food.FoodDtos.FoodCategoryDto;
import com.cinepulse.food.FoodDtos.FoodComboDto;
import com.cinepulse.food.FoodDtos.FoodItemDto;
import com.cinepulse.food.FoodDtos.FoodMenuResponse;
import com.cinepulse.food.FoodDtos.FoodOrderSelectionItem;
import com.cinepulse.food.FoodDtos.FoodOrderStatusHistoryDto;
import com.cinepulse.food.FoodDtos.UpsertBookingFoodOrderRequest;
import com.cinepulse.food.FoodDtos.UpsertFoodItemRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@Profile("!foundation-smoke")
public class FoodService {

    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "ORDER_RECEIVED", Set.of("PREPARING", "CANCELLED", "FAILED"),
            "PREPARING", Set.of("OUT_FOR_DELIVERY", "DELIVERED", "FAILED"),
            "OUT_FOR_DELIVERY", Set.of("DELIVERED", "FAILED")
    );

    private final JdbcTemplate jdbcTemplate;

    public FoodService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public FoodMenuResponse getMenu(boolean includeInactive) {
        List<FoodCategoryDto> categories = jdbcTemplate.query(
                """
                SELECT id, name, display_order, is_active
                FROM public.food_categories
                """ + (includeInactive ? "" : " WHERE is_active = TRUE ") + """
                ORDER BY display_order ASC, id ASC
                """,
                (rs, rn) -> new FoodCategoryDto(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getInt("display_order"),
                        rs.getBoolean("is_active")
                )
        );

        List<FoodItemDto> items = jdbcTemplate.query(
                """
                SELECT fi.id, fi.category_id, fc.name AS category_name, fi.name, fi.description,
                       fi.portion_label, fi.price, fi.image_url, fi.is_veg, fi.is_available,
                       fi.is_active, fi.max_qty_per_order
                FROM public.food_items fi
                INNER JOIN public.food_categories fc ON fc.id = fi.category_id
                """ + (includeInactive ? "" : " WHERE fi.is_active = TRUE AND fc.is_active = TRUE ") + """
                ORDER BY fc.display_order ASC, fi.id ASC
                """,
                (rs, rn) -> new FoodItemDto(
                        rs.getLong("id"),
                        rs.getLong("category_id"),
                        rs.getString("category_name"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("portion_label"),
                        rs.getBigDecimal("price"),
                        rs.getString("image_url"),
                        rs.getBoolean("is_veg"),
                        rs.getBoolean("is_available"),
                        rs.getBoolean("is_active"),
                        rs.getInt("max_qty_per_order")
                )
        );

        Map<Long, List<String>> comboComponents = new LinkedHashMap<>();
        jdbcTemplate.query(
                """
                SELECT fci.combo_id, fi.name, fci.quantity
                FROM public.food_combo_items fci
                INNER JOIN public.food_items fi ON fi.id = fci.food_item_id
                ORDER BY fci.combo_id ASC, fi.id ASC
                """,
                rs -> {
                    long comboId = rs.getLong("combo_id");
                    int qty = rs.getInt("quantity");
                    String label = (qty > 1 ? qty + "x " : "") + rs.getString("name");
                    comboComponents.computeIfAbsent(comboId, k -> new ArrayList<>()).add(label);
                }
        );

        List<FoodComboDto> combos = jdbcTemplate.query(
                """
                SELECT co.id, co.category_id, fc.name AS category_name, co.name, co.description,
                       co.price, co.image_url, co.is_veg, co.is_available, co.is_active, co.max_qty_per_order
                FROM public.food_combos co
                INNER JOIN public.food_categories fc ON fc.id = co.category_id
                """ + (includeInactive ? "" : " WHERE co.is_active = TRUE AND fc.is_active = TRUE ") + """
                ORDER BY fc.display_order ASC, co.id ASC
                """,
                (rs, rn) -> {
                    long id = rs.getLong("id");
                    return new FoodComboDto(
                            id,
                            rs.getLong("category_id"),
                            rs.getString("category_name"),
                            rs.getString("name"),
                            rs.getString("description"),
                            rs.getBigDecimal("price"),
                            rs.getString("image_url"),
                            rs.getBoolean("is_veg"),
                            rs.getBoolean("is_available"),
                            rs.getBoolean("is_active"),
                            rs.getInt("max_qty_per_order"),
                            comboComponents.getOrDefault(id, List.of())
                    );
                }
        );

        return new FoodMenuResponse(categories, items, combos);
    }

    @Transactional
    public BookingFoodOrderDto upsertBookingFoodOrder(
            long userId,
            long bookingId,
            UpsertBookingFoodOrderRequest request
    ) {
        Map<String, Object> bk = jdbcTemplate.query(
                """
                SELECT b.id, b.user_id, b.status, b.hold_expires_at,
                       sh.start_at, sh.interval_offset_minutes, sh.food_cutoff_minutes, sh.interval_delivery_fee
                FROM public.bookings b
                INNER JOIN public.shows sh ON sh.id = b.show_id
                WHERE b.id = ?
                FOR UPDATE OF b
                """,
                rs -> rs.next() ? Map.of(
                        "userId", rs.getLong("user_id"),
                        "status", rs.getString("status"),
                        "holdExpiresAt", toInstant(rs.getTimestamp("hold_expires_at")),
                        "startAt", toInstant(rs.getTimestamp("start_at")),
                        "intervalOffsetMinutes", rs.getInt("interval_offset_minutes"),
                        "foodCutoffMinutes", rs.getInt("food_cutoff_minutes"),
                        "intervalDeliveryFee", rs.getBigDecimal("interval_delivery_fee")
                ) : null,
                bookingId
        );
        if (bk == null) {
            throw new NotFoundException("BOOKING_NOT_FOUND", "Booking not found");
        }
        if (!Objects.equals(((Number) bk.get("userId")).longValue(), userId)) {
            throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
        }

        String bookingStatus = (String) bk.get("status");
        Instant now = Instant.now();
        Instant showStartAt = (Instant) bk.get("startAt");
        int intervalOffset = ((Number) bk.get("intervalOffsetMinutes")).intValue();
        int cutoffMinutes = ((Number) bk.get("foodCutoffMinutes")).intValue();
        BigDecimal configDeliveryFee = (BigDecimal) bk.get("intervalDeliveryFee");

        boolean isConfirmedAddon = "CONFIRMED".equals(bookingStatus);
        if ("HOLD".equals(bookingStatus)) {
            Instant holdExp = (Instant) bk.get("holdExpiresAt");
            if (holdExp == null || !holdExp.isAfter(now)) {
                throw new ConflictException("HOLD_EXPIRED", "Your seat hold has expired");
            }
        } else if (isConfirmedAddon) {
            Instant cutoffAt = showStartAt.minus(cutoffMinutes, ChronoUnit.MINUTES);
            if (now.isAfter(cutoffAt)) {
                throw new BadRequestException(
                        "FOOD_ORDER_CUTOFF_PASSED",
                        "Pre-order cutoff time has passed for this show"
                );
            }
        } else {
            throw new ConflictException(
                    "BOOKING_NOT_ELIGIBLE",
                    "Food can only be attached to HOLD or CONFIRMED bookings"
            );
        }

        List<FoodOrderSelectionItem> selections = request.items() == null ? List.of() : request.items();
        if (selections.isEmpty()) {
            if ("HOLD".equals(bookingStatus)) {
                jdbcTemplate.update(
                        "DELETE FROM public.booking_food_orders WHERE booking_id = ? AND status = 'PENDING_PAYMENT'",
                        bookingId
                );
                return null;
            }
            throw new BadRequestException("EMPTY_FOOD_SELECTION", "Select at least one food item or combo");
        }

        String orderType = (request.orderType() == null || request.orderType().isBlank())
                ? "PICKUP"
                : request.orderType().trim();

        Long deliverySeatId = null;
        String deliverySeatLabel = null;
        BigDecimal deliveryFee = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        Instant scheduledDeliveryAt = null;

        if ("INTERVAL_SEAT_DELIVERY".equals(orderType)) {
            List<Map<String, Object>> bookingSeats = jdbcTemplate.queryForList(
                    "SELECT seat_id, seat_number_snapshot FROM public.booking_seats WHERE booking_id = ? ORDER BY seat_id ASC",
                    bookingId
            );
            if (bookingSeats.isEmpty()) {
                throw new BadRequestException("NO_BOOKING_SEATS", "No seats found for interval delivery");
            }
            if (request.deliverySeatId() != null) {
                Map<String, Object> matched = bookingSeats.stream()
                        .filter(s -> Objects.equals(((Number) s.get("seat_id")).longValue(), request.deliverySeatId()))
                        .findFirst()
                        .orElseThrow(() -> new BadRequestException(
                                "INVALID_DELIVERY_SEAT",
                                "Selected delivery seat does not belong to this booking"
                        ));
                deliverySeatId = ((Number) matched.get("seat_id")).longValue();
                deliverySeatLabel = (String) matched.get("seat_number_snapshot");
            } else {
                Map<String, Object> firstSeat = bookingSeats.getFirst();
                deliverySeatId = ((Number) firstSeat.get("seat_id")).longValue();
                deliverySeatLabel = (String) firstSeat.get("seat_number_snapshot");
            }
            deliveryFee = configDeliveryFee.setScale(2, RoundingMode.HALF_UP);
            scheduledDeliveryAt = showStartAt.plus(intervalOffset, ChronoUnit.MINUTES);
        }

        BigDecimal foodSubtotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        record ResolvedLine(Long itemId, Long comboId, String name, BigDecimal unitPrice, int qty, BigDecimal lineTotal) {}
        List<ResolvedLine> resolvedLines = new ArrayList<>();

        for (FoodOrderSelectionItem sel : selections) {
            boolean hasItem = sel.foodItemId() != null;
            boolean hasCombo = sel.foodComboId() != null;
            if (hasItem == hasCombo) {
                throw new BadRequestException("INVALID_FOOD_SELECTION", "Specify either foodItemId or foodComboId");
            }
            if (hasItem) {
                Map<String, Object> row = jdbcTemplate.query(
                        """
                        SELECT id, name, price, is_available, is_active, max_qty_per_order
                        FROM public.food_items WHERE id = ?
                        """,
                        rs -> rs.next() ? Map.of(
                                "name", rs.getString("name"),
                                "price", rs.getBigDecimal("price"),
                                "available", rs.getBoolean("is_available"),
                                "active", rs.getBoolean("is_active"),
                                "maxQty", rs.getInt("max_qty_per_order")
                        ) : null,
                        sel.foodItemId()
                );
                if (row == null || !Boolean.TRUE.equals(row.get("active")) || !Boolean.TRUE.equals(row.get("available"))) {
                    throw new BadRequestException("FOOD_ITEM_UNAVAILABLE", "Selected food item is currently unavailable");
                }
                int maxQty = ((Number) row.get("maxQty")).intValue();
                if (sel.quantity() > maxQty) {
                    throw new BadRequestException("FOOD_QTY_EXCEEDED", "Maximum quantity per order for " + row.get("name") + " is " + maxQty);
                }
                BigDecimal unitPrice = ((BigDecimal) row.get("price")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(sel.quantity())).setScale(2, RoundingMode.HALF_UP);
                foodSubtotal = foodSubtotal.add(lineTotal);
                resolvedLines.add(new ResolvedLine(sel.foodItemId(), null, (String) row.get("name"), unitPrice, sel.quantity(), lineTotal));
            } else {
                Map<String, Object> row = jdbcTemplate.query(
                        """
                        SELECT id, name, price, is_available, is_active, max_qty_per_order
                        FROM public.food_combos WHERE id = ?
                        """,
                        rs -> rs.next() ? Map.of(
                                "name", rs.getString("name"),
                                "price", rs.getBigDecimal("price"),
                                "available", rs.getBoolean("is_available"),
                                "active", rs.getBoolean("is_active"),
                                "maxQty", rs.getInt("max_qty_per_order")
                        ) : null,
                        sel.foodComboId()
                );
                if (row == null || !Boolean.TRUE.equals(row.get("active")) || !Boolean.TRUE.equals(row.get("available"))) {
                    throw new BadRequestException("FOOD_COMBO_UNAVAILABLE", "Selected combo is currently unavailable");
                }
                int maxQty = ((Number) row.get("maxQty")).intValue();
                if (sel.quantity() > maxQty) {
                    throw new BadRequestException("FOOD_QTY_EXCEEDED", "Maximum quantity per order for " + row.get("name") + " is " + maxQty);
                }
                BigDecimal unitPrice = ((BigDecimal) row.get("price")).setScale(2, RoundingMode.HALF_UP);
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(sel.quantity())).setScale(2, RoundingMode.HALF_UP);
                foodSubtotal = foodSubtotal.add(lineTotal);
                resolvedLines.add(new ResolvedLine(null, sel.foodComboId(), (String) row.get("name"), unitPrice, sel.quantity(), lineTotal));
            }
        }

        BigDecimal foodTotal = foodSubtotal.add(deliveryFee).setScale(2, RoundingMode.HALF_UP);
        String targetStatus = isConfirmedAddon ? "ORDER_RECEIVED" : "PENDING_PAYMENT";

        Long existingOrderId = jdbcTemplate.query(
                "SELECT id, status FROM public.booking_food_orders WHERE booking_id = ?",
                rs -> rs.next() ? rs.getLong("id") : null,
                bookingId
        );

        Long orderId;
        if (existingOrderId != null) {
            jdbcTemplate.update("DELETE FROM public.booking_food_order_items WHERE food_order_id = ?", existingOrderId);
            jdbcTemplate.update(
                    """
                    UPDATE public.booking_food_orders
                    SET order_type = ?,
                        delivery_seat_id = ?,
                        delivery_seat_label = ?,
                        food_subtotal = ?,
                        delivery_fee = ?,
                        food_total = ?,
                        status = ?,
                        scheduled_delivery_at = ?,
                        updated_at = NOW()
                    WHERE id = ?
                    """,
                    orderType,
                    deliverySeatId,
                    deliverySeatLabel,
                    foodSubtotal,
                    deliveryFee,
                    foodTotal,
                    targetStatus,
                    scheduledDeliveryAt == null ? null : Timestamp.from(scheduledDeliveryAt),
                    existingOrderId
            );
            orderId = existingOrderId;
        } else {
            orderId = jdbcTemplate.queryForObject(
                    """
                    INSERT INTO public.booking_food_orders (
                        booking_id, order_type, delivery_seat_id, delivery_seat_label,
                        food_subtotal, delivery_fee, food_total, status, scheduled_delivery_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    RETURNING id
                    """,
                    Long.class,
                    bookingId,
                    orderType,
                    deliverySeatId,
                    deliverySeatLabel,
                    foodSubtotal,
                    deliveryFee,
                    foodTotal,
                    targetStatus,
                    scheduledDeliveryAt == null ? null : Timestamp.from(scheduledDeliveryAt)
            );
        }

        for (ResolvedLine line : resolvedLines) {
            jdbcTemplate.update(
                    """
                    INSERT INTO public.booking_food_order_items (
                        food_order_id, food_item_id, food_combo_id, item_name_snapshot,
                        unit_price_snapshot, quantity, line_total
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    orderId,
                    line.itemId(),
                    line.comboId(),
                    line.name(),
                    line.unitPrice(),
                    line.qty(),
                    line.lineTotal()
            );
        }

        jdbcTemplate.update(
                """
                INSERT INTO public.food_order_status_history (food_order_id, old_status, new_status, updated_by_user_id, note)
                VALUES (?, NULL, ?, ?, ?)
                """,
                orderId,
                targetStatus,
                userId,
                isConfirmedAddon ? "Add-on food order placed from M-Ticket" : "Snacks attached to pending booking"
        );

        return getBookingFoodOrder(userId, false, bookingId);
    }

    @Transactional
    public void onBookingConfirmed(long bookingId, long userId) {
        Long orderId = jdbcTemplate.query(
                "SELECT id FROM public.booking_food_orders WHERE booking_id = ? AND status = 'PENDING_PAYMENT'",
                rs -> rs.next() ? rs.getLong("id") : null,
                bookingId
        );
        if (orderId == null) {
            return;
        }
        jdbcTemplate.update(
                "UPDATE public.booking_food_orders SET status = 'ORDER_RECEIVED', updated_at = NOW() WHERE id = ?",
                orderId
        );
        jdbcTemplate.update(
                """
                INSERT INTO public.food_order_status_history (food_order_id, old_status, new_status, updated_by_user_id, note)
                VALUES (?, 'PENDING_PAYMENT', 'ORDER_RECEIVED', ?, 'Booking confirmed (simulated payment)')
                """,
                orderId,
                userId
        );
    }

    @Transactional(readOnly = true)
    public BookingFoodOrderDto getBookingFoodOrder(long userId, boolean isAdmin, long bookingId) {
        Long ownerId = jdbcTemplate.query(
                "SELECT user_id FROM public.bookings WHERE id = ?",
                rs -> rs.next() ? rs.getLong("user_id") : null,
                bookingId
        );
        if (ownerId == null) {
            throw new NotFoundException("BOOKING_NOT_FOUND", "Booking not found");
        }
        if (!isAdmin && !Objects.equals(ownerId, userId)) {
            throw new ForbiddenException("BOOKING_FORBIDDEN", "You do not own this booking");
        }
        return loadFoodOrderBySql("WHERE bfo.booking_id = ?", bookingId);
    }

    @Transactional
    public BookingFoodOrderDto cancelFoodOrder(long userId, long bookingId) {
        BookingFoodOrderDto existing = getBookingFoodOrder(userId, false, bookingId);
        if (existing == null) {
            throw new NotFoundException("FOOD_ORDER_NOT_FOUND", "No food order found for this booking");
        }
        if (!"ORDER_RECEIVED".equals(existing.status()) && !"PENDING_PAYMENT".equals(existing.status())) {
            throw new ConflictException(
                    "FOOD_ORDER_ALREADY_PREPARING",
                    "Food order cannot be cancelled after preparation has started"
            );
        }
        BigDecimal refund = "ORDER_RECEIVED".equals(existing.status())
                ? existing.foodTotal()
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        jdbcTemplate.update(
                """
                UPDATE public.booking_food_orders
                SET status = 'CANCELLED',
                    refunded_amount = ?,
                    updated_at = NOW()
                WHERE id = ?
                """,
                refund,
                existing.id()
        );
        jdbcTemplate.update(
                """
                INSERT INTO public.food_order_status_history (food_order_id, old_status, new_status, updated_by_user_id, note)
                VALUES (?, ?, 'CANCELLED', ?, 'Cancelled by customer')
                """,
                existing.id(),
                existing.status(),
                userId
        );
        return getBookingFoodOrder(userId, false, bookingId);
    }

    @Transactional(readOnly = true)
    public List<BookingFoodOrderDto> listAdminOrders(String statusFilter, Long theaterId) {
        StringBuilder sql = new StringBuilder("""
                SELECT bfo.id
                FROM public.booking_food_orders bfo
                INNER JOIN public.bookings b ON b.id = bfo.booking_id
                INNER JOIN public.shows sh ON sh.id = b.show_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                WHERE bfo.status <> 'PENDING_PAYMENT'
                """);
        List<Object> params = new ArrayList<>();
        if (statusFilter != null && !statusFilter.isBlank()) {
            sql.append(" AND bfo.status = ?");
            params.add(statusFilter.trim());
        }
        if (theaterId != null) {
            sql.append(" AND sc.theater_id = ?");
            params.add(theaterId);
        }
        sql.append(" ORDER BY COALESCE(bfo.scheduled_delivery_at, sh.start_at) ASC, bfo.id DESC LIMIT 100");
        List<Long> ids = jdbcTemplate.queryForList(sql.toString(), Long.class, params.toArray());
        List<BookingFoodOrderDto> result = new ArrayList<>(ids.size());
        for (Long id : ids) {
            BookingFoodOrderDto dto = loadFoodOrderBySql("WHERE bfo.id = ?", id);
            if (dto != null) result.add(dto);
        }
        return result;
    }

    @Transactional
    public BookingFoodOrderDto advanceOrderStatus(long adminUserId, long foodOrderId, String newStatus, String note) {
        BookingFoodOrderDto current = loadFoodOrderBySql("WHERE bfo.id = ?", foodOrderId);
        if (current == null) {
            throw new NotFoundException("FOOD_ORDER_NOT_FOUND", "Food order not found");
        }
        String target = newStatus.trim();
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(current.status(), Set.of());
        if (!allowed.contains(target)) {
            throw new ConflictException(
                    "INVALID_STATUS_TRANSITION",
                    "Cannot transition food order from " + current.status() + " to " + target
            );
        }
        BigDecimal refunded = "CANCELLED".equals(target) ? current.foodTotal() : current.refundedAmount();
        jdbcTemplate.update(
                "UPDATE public.booking_food_orders SET status = ?, refunded_amount = ?, updated_at = NOW() WHERE id = ?",
                target,
                refunded,
                foodOrderId
        );
        jdbcTemplate.update(
                """
                INSERT INTO public.food_order_status_history (food_order_id, old_status, new_status, updated_by_user_id, note)
                VALUES (?, ?, ?, ?, ?)
                """,
                foodOrderId,
                current.status(),
                target,
                adminUserId,
                (note == null || note.isBlank()) ? "Updated by staff" : note.trim()
        );
        return loadFoodOrderBySql("WHERE bfo.id = ?", foodOrderId);
    }

    @Transactional
    public int simulateDemoTick(long adminUserId) {
        List<Map<String, Object>> active = jdbcTemplate.queryForList(
                """
                SELECT id, status
                FROM public.booking_food_orders
                WHERE status IN ('ORDER_RECEIVED', 'PREPARING', 'OUT_FOR_DELIVERY')
                ORDER BY id ASC
                LIMIT 20
                """
        );
        int updated = 0;
        for (Map<String, Object> row : active) {
            long id = ((Number) row.get("id")).longValue();
            String st = (String) row.get("status");
            String next = switch (st) {
                case "ORDER_RECEIVED" -> "PREPARING";
                case "PREPARING" -> "OUT_FOR_DELIVERY";
                case "OUT_FOR_DELIVERY" -> "DELIVERED";
                default -> null;
            };
            if (next != null) {
                advanceOrderStatus(adminUserId, id, next, "DEMO auto-simulator step");
                updated++;
            }
        }
        return updated;
    }

    @Transactional
    public FoodItemDto createFoodItem(UpsertFoodItemRequest req) {
        Long id = jdbcTemplate.queryForObject(
                """
                INSERT INTO public.food_items (
                    category_id, name, description, portion_label, price, image_url,
                    is_veg, is_available, is_active, max_qty_per_order
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                Long.class,
                req.categoryId(),
                req.name().trim(),
                req.description(),
                req.portionLabel(),
                req.price().setScale(2, RoundingMode.HALF_UP),
                req.imageUrl(),
                req.veg(),
                req.available(),
                req.active(),
                req.maxQtyPerOrder()
        );
        return getMenu(true).items().stream().filter(i -> Objects.equals(i.id(), id)).findFirst().orElseThrow();
    }

    @Transactional
    public FoodItemDto updateFoodItem(long itemId, UpsertFoodItemRequest req) {
        int rows = jdbcTemplate.update(
                """
                UPDATE public.food_items
                SET category_id = ?,
                    name = ?,
                    description = ?,
                    portion_label = ?,
                    price = ?,
                    image_url = ?,
                    is_veg = ?,
                    is_available = ?,
                    is_active = ?,
                    max_qty_per_order = ?
                WHERE id = ?
                """,
                req.categoryId(),
                req.name().trim(),
                req.description(),
                req.portionLabel(),
                req.price().setScale(2, RoundingMode.HALF_UP),
                req.imageUrl(),
                req.veg(),
                req.available(),
                req.active(),
                req.maxQtyPerOrder(),
                itemId
        );
        if (rows == 0) {
            throw new NotFoundException("FOOD_ITEM_NOT_FOUND", "Food item not found");
        }
        return getMenu(true).items().stream().filter(i -> Objects.equals(i.id(), itemId)).findFirst().orElseThrow();
    }

    private BookingFoodOrderDto loadFoodOrderBySql(String whereClause, Object param) {
        BookingFoodOrderDto header = jdbcTemplate.query(
                """
                SELECT bfo.id, bfo.booking_id, b.booking_reference, m.title AS movie_title,
                       t.name AS theater_name, sc.name AS screen_name, sh.start_at,
                       sh.food_cutoff_minutes, bfo.order_type, bfo.delivery_seat_id,
                       bfo.delivery_seat_label, bfo.food_subtotal, bfo.delivery_fee,
                       bfo.food_total, bfo.status, bfo.scheduled_delivery_at, bfo.refunded_amount
                FROM public.booking_food_orders bfo
                INNER JOIN public.bookings b ON b.id = bfo.booking_id
                INNER JOIN public.shows sh ON sh.id = b.show_id
                INNER JOIN public.movies m ON m.id = sh.movie_id
                INNER JOIN public.screens sc ON sc.id = sh.screen_id
                INNER JOIN public.theaters t ON t.id = sc.theater_id
                """ + whereClause,
                rs -> {
                    if (!rs.next()) return null;
                    Instant startAt = toInstant(rs.getTimestamp("start_at"));
                    int cutoffMin = rs.getInt("food_cutoff_minutes");
                    return new BookingFoodOrderDto(
                            rs.getLong("id"),
                            rs.getLong("booking_id"),
                            rs.getString("booking_reference"),
                            rs.getString("movie_title"),
                            rs.getString("theater_name"),
                            rs.getString("screen_name"),
                            startAt,
                            rs.getString("order_type"),
                            rs.getObject("delivery_seat_id", Long.class),
                            rs.getString("delivery_seat_label"),
                            rs.getBigDecimal("food_subtotal"),
                            rs.getBigDecimal("delivery_fee"),
                            rs.getBigDecimal("food_total"),
                            rs.getString("status"),
                            toInstant(rs.getTimestamp("scheduled_delivery_at")),
                            startAt == null ? null : startAt.minus(cutoffMin, ChronoUnit.MINUTES),
                            rs.getBigDecimal("refunded_amount"),
                            List.of(),
                            List.of()
                    );
                },
                param
        );
        if (header == null) {
            return null;
        }
        List<BookingFoodOrderItemDto> items = jdbcTemplate.query(
                """
                SELECT id, food_item_id, food_combo_id, item_name_snapshot,
                       unit_price_snapshot, quantity, line_total
                FROM public.booking_food_order_items
                WHERE food_order_id = ?
                ORDER BY id ASC
                """,
                (rs, rn) -> new BookingFoodOrderItemDto(
                        rs.getLong("id"),
                        rs.getObject("food_item_id", Long.class),
                        rs.getObject("food_combo_id", Long.class),
                        rs.getString("item_name_snapshot"),
                        rs.getBigDecimal("unit_price_snapshot"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("line_total")
                ),
                header.id()
        );
        List<FoodOrderStatusHistoryDto> history = jdbcTemplate.query(
                """
                SELECT old_status, new_status, note, changed_at
                FROM public.food_order_status_history
                WHERE food_order_id = ?
                ORDER BY changed_at ASC, id ASC
                """,
                (rs, rn) -> new FoodOrderStatusHistoryDto(
                        rs.getString("old_status"),
                        rs.getString("new_status"),
                        rs.getString("note"),
                        toInstant(rs.getTimestamp("changed_at"))
                ),
                header.id()
        );
        return new BookingFoodOrderDto(
                header.id(),
                header.bookingId(),
                header.bookingReference(),
                header.movieTitle(),
                header.theaterName(),
                header.screenName(),
                header.showStartAt(),
                header.orderType(),
                header.deliverySeatId(),
                header.deliverySeatLabel(),
                header.foodSubtotal(),
                header.deliveryFee(),
                header.foodTotal(),
                header.status(),
                header.scheduledDeliveryAt(),
                header.cutoffAt(),
                header.refundedAmount(),
                items,
                history
        );
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
