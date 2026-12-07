package com.cinepulse.coupon;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long> {

    @Query(value = "SELECT NOW()", nativeQuery = true)
    Instant selectDbNow();

    Optional<Coupon> findByCodeIgnoreCase(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Coupon c WHERE LOWER(c.code) = LOWER(:code)")
    Optional<Coupon> findByCodeIgnoreCaseForUpdate(@Param("code") String code);

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Long id);

    @Query("""
            SELECT c
            FROM Coupon c
            WHERE c.active = true
              AND c.validFrom <= :dbNow
              AND c.validUntil >= :dbNow
              AND c.usedCount < c.usageLimit
            ORDER BY c.validUntil ASC, c.id ASC
            """)
    List<Coupon> findActiveOffers(@Param("dbNow") Instant dbNow);

    @Query("""
            SELECT c
            FROM Coupon c
            WHERE (:active IS NULL OR c.active = :active)
              AND (:searchPattern IS NULL
                   OR LOWER(c.code) LIKE :searchPattern ESCAPE '\\'
                   OR LOWER(c.description) LIKE :searchPattern ESCAPE '\\')
            ORDER BY c.id DESC
            """)
    Page<Coupon> findAdminCoupons(
            @Param("active") Boolean active,
            @Param("searchPattern") String searchPattern,
            Pageable pageable
    );

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("""
            UPDATE Coupon c
            SET c.usedCount = c.usedCount + 1
            WHERE c.id = :couponId
              AND c.usedCount < c.usageLimit
            """)
    int incrementUsedCountIfAvailable(@Param("couponId") Long couponId);
}
