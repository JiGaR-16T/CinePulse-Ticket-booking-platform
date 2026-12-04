package com.cinepulse.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class ScreenFormatId implements Serializable {

    @Column(name = "screen_id", nullable = false)
    private Long screenId;

    @Column(name = "format_id", nullable = false)
    private Long formatId;

    protected ScreenFormatId() {
    }

    public ScreenFormatId(Long screenId, Long formatId) {
        this.screenId = screenId;
        this.formatId = formatId;
    }

    public Long getScreenId() {
        return screenId;
    }

    public Long getFormatId() {
        return formatId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ScreenFormatId that)) return false;
        return Objects.equals(screenId, that.screenId) && Objects.equals(formatId, that.formatId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(screenId, formatId);
    }
}
