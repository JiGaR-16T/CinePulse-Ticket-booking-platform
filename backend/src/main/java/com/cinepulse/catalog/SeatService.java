package com.cinepulse.catalog;

import com.cinepulse.catalog.CatalogDtos.BulkSeatsRequest;
import com.cinepulse.catalog.CatalogDtos.BulkSeatsResponse;
import com.cinepulse.catalog.CatalogDtos.SeatCategoryDto;
import com.cinepulse.catalog.CatalogDtos.SeatCategoryRequest;
import com.cinepulse.catalog.CatalogDtos.SeatDto;
import com.cinepulse.catalog.CatalogDtos.SeatToggleRequest;
import com.cinepulse.common.AuditService;
import com.cinepulse.common.BadRequestException;
import com.cinepulse.common.ConflictException;
import com.cinepulse.common.NotFoundException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@Profile("!foundation-smoke")
public class SeatService {

    private static final int MAX_BULK_SEATS_PER_REQUEST = 100;

    private final SeatCategoryRepository seatCategoryRepository;
    private final SeatRepository seatRepository;
    private final ScreenRepository screenRepository;
    private final AuditService auditService;

    public SeatService(
            SeatCategoryRepository seatCategoryRepository,
            SeatRepository seatRepository,
            ScreenRepository screenRepository,
            AuditService auditService
    ) {
        this.seatCategoryRepository = seatCategoryRepository;
        this.seatRepository = seatRepository;
        this.screenRepository = screenRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<SeatCategoryDto> listSeatCategories() {
        return seatCategoryRepository.findAllByOrderByDisplayOrderAscIdAsc().stream()
                .map(SeatService::toCategoryDto)
                .toList();
    }

    @Transactional
    public SeatCategoryDto createSeatCategory(long actorId, SeatCategoryRequest req) {
        if (seatCategoryRepository.existsByNameIgnoreCase(req.name())) {
            throw new ConflictException("DUPLICATE_SEAT_CATEGORY", "Seat category name already exists");
        }
        int order = req.displayOrder() != null ? req.displayOrder() : 1;
        SeatCategory saved = seatCategoryRepository.saveAndFlush(
                new SeatCategory(req.name(), req.defaultMultiplier().setScale(2, RoundingMode.HALF_UP), order)
        );
        auditService.record(
                actorId,
                "ADMIN_SEAT_CATEGORY_CREATE",
                "seat_categories",
                saved.getId(),
                Map.of("name", saved.getName(), "defaultMultiplier", saved.getDefaultMultiplier().toString())
        );
        return toCategoryDto(saved);
    }

    @Transactional
    public SeatCategoryDto updateSeatCategory(long actorId, long id, SeatCategoryRequest req) {
        SeatCategory category = seatCategoryRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("SEAT_CATEGORY_NOT_FOUND", "Seat category not found"));
        if (seatCategoryRepository.existsByNameIgnoreCaseAndIdNot(req.name(), id)) {
            throw new ConflictException("DUPLICATE_SEAT_CATEGORY", "Seat category name already exists");
        }
        int order = req.displayOrder() != null ? req.displayOrder() : category.getDisplayOrder();
        category.update(req.name(), req.defaultMultiplier().setScale(2, RoundingMode.HALF_UP), order);
        seatCategoryRepository.flush();
        auditService.record(
                actorId,
                "ADMIN_SEAT_CATEGORY_UPDATE",
                "seat_categories",
                category.getId(),
                Map.of("name", category.getName(), "defaultMultiplier", category.getDefaultMultiplier().toString())
        );
        return toCategoryDto(category);
    }

    @Transactional(readOnly = true)
    public List<SeatDto> listScreenSeats(long screenId) {
        if (!screenRepository.existsById(screenId)) {
            throw new NotFoundException("SCREEN_NOT_FOUND", "Screen not found");
        }
        return seatRepository.findWithCategoryByScreenId(screenId).stream()
                .map(SeatService::toSeatDto)
                .toList();
    }

    @Transactional
    public BulkSeatsResponse bulkCreateSeats(long actorId, long screenId, BulkSeatsRequest req) {
        Screen screen = screenRepository.findById(screenId)
                .orElseThrow(() -> new NotFoundException("SCREEN_NOT_FOUND", "Screen not found"));
        SeatCategory category = seatCategoryRepository.findById(req.seatCategoryId())
                .orElseThrow(() -> new BadRequestException(
                        "UNKNOWN_SEAT_CATEGORY",
                        "Seat category does not exist: " + req.seatCategoryId()
                ));

        if (req.colFrom() > req.colTo()) {
            throw new BadRequestException("INVALID_SEAT_RANGE", "colFrom must be less than or equal to colTo");
        }
        int count = req.colTo() - req.colFrom() + 1;
        if (count > MAX_BULK_SEATS_PER_REQUEST) {
            throw new BadRequestException(
                    "INVALID_SEAT_RANGE",
                    "Cannot create more than " + MAX_BULK_SEATS_PER_REQUEST + " seats in one request"
            );
        }

        if (seatRepository.countOverlappingInRow(screenId, req.rowLabel(), req.colFrom(), req.colTo()) > 0) {
            throw new ConflictException(
                    "DUPLICATE_SEAT",
                    "One or more seats already exist in row " + req.rowLabel() + " on screen " + screenId
            );
        }

        List<Seat> toCreate = new ArrayList<>(count);
        for (int col = req.colFrom(); col <= req.colTo(); col++) {
            String seatNumber = req.rowLabel() + col;
            if (seatNumber.length() > 16) {
                throw new BadRequestException("INVALID_SEAT_RANGE", "Seat number exceeds 16 characters: " + seatNumber);
            }
            toCreate.add(new Seat(screen, category, seatNumber, req.rowLabel(), col, true));
        }

        List<Seat> saved = seatRepository.saveAllAndFlush(toCreate);
        int activeTotal = refreshScreenTotalSeats(screen);

        auditService.record(
                actorId,
                "ADMIN_SEAT_BULK_CREATE",
                "screens",
                screenId,
                Map.of(
                        "rowLabel", req.rowLabel(),
                        "colFrom", req.colFrom(),
                        "colTo", req.colTo(),
                        "createdCount", saved.size(),
                        "totalActiveSeats", activeTotal
                )
        );
        return new BulkSeatsResponse(
                screenId,
                saved.size(),
                activeTotal,
                saved.stream().map(SeatService::toSeatDto).toList()
        );
    }

    @Transactional
    public SeatDto toggleSeatActive(long actorId, long seatId, SeatToggleRequest req) {
        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new NotFoundException("SEAT_NOT_FOUND", "Seat not found"));
        boolean active = Boolean.TRUE.equals(req.isActive());
        seat.setActive(active);
        seatRepository.flush();

        Screen screen = seat.getScreen();
        int activeTotal = refreshScreenTotalSeats(screen);

        auditService.record(
                actorId,
                "ADMIN_SEAT_TOGGLE",
                "seats",
                seatId,
                Map.of("screenId", screen.getId(), "isActive", active, "totalActiveSeats", activeTotal)
        );
        seat.getSeatCategory().getName();
        return toSeatDto(seat);
    }

    private int refreshScreenTotalSeats(Screen screen) {
        int activeCount = Math.toIntExact(seatRepository.countActiveByScreenId(screen.getId()));
        screen.setTotalSeats(activeCount);
        screenRepository.flush();
        return activeCount;
    }

    private static SeatCategoryDto toCategoryDto(SeatCategory sc) {
        return new SeatCategoryDto(sc.getId(), sc.getName(), sc.getDefaultMultiplier(), sc.getDisplayOrder());
    }

    private static SeatDto toSeatDto(Seat seat) {
        SeatCategory cat = seat.getSeatCategory();
        return new SeatDto(
                seat.getId(),
                seat.getScreen().getId(),
                cat.getId(),
                cat.getName(),
                cat.getDefaultMultiplier(),
                seat.getSeatNumber(),
                seat.getSeatRow(),
                seat.getSeatCol(),
                seat.isActive()
        );
    }
}
