package com.cinepulse.catalog;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "screen_formats")
public class ScreenFormat {

    @EmbeddedId
    private ScreenFormatId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "screen_id", nullable = false, insertable = false, updatable = false)
    private Screen screen;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "format_id", nullable = false, insertable = false, updatable = false)
    private Format format;

    protected ScreenFormat() {
    }

    public ScreenFormat(Screen screen, Format format) {
        this.id = new ScreenFormatId(screen.getId(), format.getId());
        this.screen = screen;
        this.format = format;
    }

    public ScreenFormatId getId() {
        return id;
    }

    public Screen getScreen() {
        return screen;
    }

    public Format getFormat() {
        return format;
    }
}
