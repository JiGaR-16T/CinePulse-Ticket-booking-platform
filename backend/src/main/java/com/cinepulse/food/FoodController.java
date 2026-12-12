package com.cinepulse.food;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.food.FoodDtos.BookingFoodOrderDto;
import com.cinepulse.food.FoodDtos.FoodMenuResponse;
import com.cinepulse.food.FoodDtos.UpsertBookingFoodOrderRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Profile("!foundation-smoke")
public class FoodController {

    private final FoodService foodService;

    public FoodController(FoodService foodService) {
        this.foodService = foodService;
    }

    @GetMapping("/food/menu")
    public FoodMenuResponse getPublicFoodMenu() {
        return foodService.getMenu(false);
    }

    @GetMapping("/bookings/{id}/food")
    public ResponseEntity<BookingFoodOrderDto> getBookingFoodOrder(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable("id") long bookingId
    ) {
        boolean isAdmin = currentUser != null && "ADMIN".equalsIgnoreCase(currentUser.role());
        BookingFoodOrderDto dto = foodService.getBookingFoodOrder(currentUser.uid(), isAdmin, bookingId);
        return dto == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(dto);
    }

    @PutMapping("/bookings/{id}/food")
    public ResponseEntity<BookingFoodOrderDto> upsertBookingFoodOrder(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable("id") long bookingId,
            @Valid @RequestBody UpsertBookingFoodOrderRequest request
    ) {
        BookingFoodOrderDto dto = foodService.upsertBookingFoodOrder(currentUser.uid(), bookingId, request);
        return dto == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(dto);
    }

    @PostMapping("/bookings/{id}/food/cancel")
    public BookingFoodOrderDto cancelBookingFoodOrder(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable("id") long bookingId
    ) {
        return foodService.cancelFoodOrder(currentUser.uid(), bookingId);
    }
}
