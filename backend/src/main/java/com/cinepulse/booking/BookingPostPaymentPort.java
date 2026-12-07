package com.cinepulse.booking;

import com.cinepulse.booking.BookingDtos.BookingDetailDto;
import com.cinepulse.booking.BookingDtos.BookingSummaryDto;
import com.cinepulse.booking.BookingDtos.CancelBookingResponse;
import com.cinepulse.common.PageResponse;

/**
 * Port bridging {@link BookingController} in {@code com.cinepulse.booking} to post-payment
 * booking views, history pagination, and cancellation/refund orchestration without creating
 * package dependency cycles across {@code payment}, {@code ticket}, or {@code refund}.
 */
public interface BookingPostPaymentPort {

    BookingDetailDto getBookingDetails(long callerUserId, boolean isAdmin, long bookingId);

    PageResponse<BookingSummaryDto> listMyBookings(long userId, String tabParam, int page, int size);

    CancelBookingResponse cancelCustomerBooking(long userId, long bookingId, String reason);
}
