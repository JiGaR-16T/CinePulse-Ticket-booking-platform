package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;

@Entity
@Table(name = "theaters")
public class Theater {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "city_id", nullable = false)
    private City city;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "area", length = 120)
    private String area;

    @Column(name = "address", nullable = false, columnDefinition = "text")
    private String address;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "logo_url", columnDefinition = "text")
    private String logoUrl;

    @Column(name = "allows_cancellation", nullable = false)
    private boolean allowsCancellation;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "facilities", nullable = false, columnDefinition = "text[]")
    private List<String> facilities = List.of("M_TICKET", "PARKING");

    protected Theater() {
    }

    public Theater(
            City city,
            String name,
            String area,
            String address,
            String timezone,
            String logoUrl,
            boolean allowsCancellation,
            boolean active
    ) {
        this.city = city;
        this.name = name;
        this.area = area;
        this.address = address;
        this.timezone = timezone;
        this.logoUrl = logoUrl;
        this.allowsCancellation = allowsCancellation;
        this.active = active;
    }

    public void update(
            City city,
            String name,
            String area,
            String address,
            String timezone,
            String logoUrl,
            boolean allowsCancellation,
            boolean active
    ) {
        this.city = city;
        this.name = name;
        this.area = area;
        this.address = address;
        this.timezone = timezone;
        this.logoUrl = logoUrl;
        this.allowsCancellation = allowsCancellation;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public City getCity() {
        return city;
    }

    public String getName() {
        return name;
    }

    public String getArea() {
        return area;
    }

    public String getAddress() {
        return address;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public boolean isAllowsCancellation() {
        return allowsCancellation;
    }

    public boolean isActive() {
        return active;
    }

    public List<String> getFacilities() {
        return facilities;
    }

    public void setFacilities(List<String> facilities) {
        this.facilities = facilities == null || facilities.isEmpty()
                ? List.of("M_TICKET", "PARKING")
                : List.copyOf(facilities);
    }
}
