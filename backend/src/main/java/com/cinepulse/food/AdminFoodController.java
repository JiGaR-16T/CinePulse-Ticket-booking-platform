package com.cinepulse.food;

import com.cinepulse.common.AuthenticatedUser;
import com.cinepulse.food.FoodDtos.AdvanceFoodOrderStatusRequest;
import com.cinepulse.food.FoodDtos.BookingFoodOrderDto;
import com.cinepulse.food.FoodDtos.FoodItemDto;
import com.cinepulse.food.FoodDtos.FoodMenuResponse;
import com.cinepulse.food.FoodDtos.UpsertFoodItemRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/food")
@PreAuthorize("hasRole('ADMIN')")
@Profile("!foundation-smoke")
public class AdminFoodController {

    private final FoodService foodService;

    public AdminFoodController(FoodService foodService) {
        this.foodService = foodService;
    }

    @GetMapping("/menu")
    public FoodMenuResponse getAdminFoodMenu() {
        return foodService.getMenu(true);
    }

    @PostMapping("/items")
    public ResponseEntity<FoodItemDto> createFoodItem(@Valid @RequestBody UpsertFoodItemRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(foodService.createFoodItem(request));
    }

    @PutMapping("/items/{id}")
    public FoodItemDto updateFoodItem(
            @PathVariable("id") long itemId,
            @Valid @RequestBody UpsertFoodItemRequest request
    ) {
        return foodService.updateFoodItem(itemId, request);
    }

    @GetMapping("/orders")
    public List<BookingFoodOrderDto> listKitchenOrders(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "theaterId", required = false) Long theaterId
    ) {
        return foodService.listAdminOrders(status, theaterId);
    }

    @PatchMapping("/orders/{id}/status")
    public BookingFoodOrderDto advanceOrderStatus(
            @AuthenticationPrincipal AuthenticatedUser adminUser,
            @PathVariable("id") long orderId,
            @Valid @RequestBody AdvanceFoodOrderStatusRequest request
    ) {
        return foodService.advanceOrderStatus(adminUser.uid(), orderId, request.newStatus(), request.note());
    }

    @PostMapping("/orders/simulate-step")
    public Map<String, Integer> simulateDemoTick(@AuthenticationPrincipal AuthenticatedUser adminUser) {
        int updatedCount = foodService.simulateDemoTick(adminUser.uid());
        return Map.of("updatedCount", updatedCount);
    }
}
