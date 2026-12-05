package com.cinepulse.show;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.show.ShowDtos.EffectiveSeatStatus;
import com.cinepulse.show.ShowDtos.ShowAvailabilityColor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShowValidationTest {

    @Test
    void statusColorFollowsSpecSection411ThresholdsExactlyWithoutRoundingDrift() {
        assertThat(ShowService.computeStatusColor(0, 100)).isEqualTo(ShowAvailabilityColor.SOLD_OUT);
        assertThat(ShowService.computeStatusColor(0, 0)).isEqualTo(ShowAvailabilityColor.SOLD_OUT);

        // Positive below 25% -> AMBER
        assertThat(ShowService.computeStatusColor(1, 100)).isEqualTo(ShowAvailabilityColor.AMBER);
        assertThat(ShowService.computeStatusColor(24, 100)).isEqualTo(ShowAvailabilityColor.AMBER);
        assertThat(ShowService.computeStatusColor(100, 401)).isEqualTo(ShowAvailabilityColor.AMBER); // 24.937%

        // Exactly 25% and above -> GREEN
        assertThat(ShowService.computeStatusColor(25, 100)).isEqualTo(ShowAvailabilityColor.GREEN);
        assertThat(ShowService.computeStatusColor(1, 4)).isEqualTo(ShowAvailabilityColor.GREEN);
        assertThat(ShowService.computeStatusColor(101, 401)).isEqualTo(ShowAvailabilityColor.GREEN);
        assertThat(ShowService.computeStatusColor(100, 100)).isEqualTo(ShowAvailabilityColor.GREEN);

        // Configured fillingFastPercent (e.g. cinepulse.show.filling-fast-percent=30)
        assertThat(ShowService.computeStatusColor(30, 100, 30)).isEqualTo(ShowAvailabilityColor.GREEN);
        assertThat(ShowService.computeStatusColor(29, 100, 30)).isEqualTo(ShowAvailabilityColor.AMBER);
        assertThat(ShowService.computeStatusColor(10, 100, 10)).isEqualTo(ShowAvailabilityColor.GREEN);
        assertThat(ShowService.computeStatusColor(9, 100, 10)).isEqualTo(ShowAvailabilityColor.AMBER);
    }

    @Test
    void effectiveSeatStatusMatchesAllFiveRowsOfSpecSection93() {
        Instant now = Instant.parse("2026-12-20T12:00:00Z");

        assertThat(ShowService.computeEffectiveSeatStatus(ShowSeatStatus.AVAILABLE, null, null, now, 10L))
                .isEqualTo(EffectiveSeatStatus.AVAILABLE);

        // Expired HOLD auto-heals on display -> AVAILABLE
        assertThat(ShowService.computeEffectiveSeatStatus(
                ShowSeatStatus.HOLD, 20L, now.minusSeconds(1), now, 10L
        )).isEqualTo(EffectiveSeatStatus.AVAILABLE);
        assertThat(ShowService.computeEffectiveSeatStatus(
                ShowSeatStatus.HOLD, 20L, now, now, 10L
        )).isEqualTo(EffectiveSeatStatus.AVAILABLE);

        // Unexpired HOLD owned by other or anonymous -> HOLD
        assertThat(ShowService.computeEffectiveSeatStatus(
                ShowSeatStatus.HOLD, 20L, now.plusSeconds(300), now, 10L
        )).isEqualTo(EffectiveSeatStatus.HOLD);
        assertThat(ShowService.computeEffectiveSeatStatus(
                ShowSeatStatus.HOLD, 20L, now.plusSeconds(300), now, null
        )).isEqualTo(EffectiveSeatStatus.HOLD);

        // Unexpired HOLD owned by caller -> HELD_BY_ME
        assertThat(ShowService.computeEffectiveSeatStatus(
                ShowSeatStatus.HOLD, 10L, now.plusSeconds(300), now, 10L
        )).isEqualTo(EffectiveSeatStatus.HELD_BY_ME);

        assertThat(ShowService.computeEffectiveSeatStatus(ShowSeatStatus.BOOKED, null, null, now, 10L))
                .isEqualTo(EffectiveSeatStatus.BOOKED);
    }

    @Test
    void parseStartAtHandlesOffsetsLocalTimesAndRejectsNonexistentOrAmbiguousDstTimes() {
        ZoneId kolkata = ZoneId.of("Asia/Kolkata");
        ZoneId newYork = ZoneId.of("America/New_York");

        assertThat(ShowService.parseStartAt("2026-12-20T19:30:00Z", kolkata))
                .isEqualTo(Instant.parse("2026-12-20T19:30:00Z"));
        assertThat(ShowService.parseStartAt("2026-12-20T19:30:00+05:30", kolkata))
                .isEqualTo(Instant.parse("2026-12-20T14:00:00Z"));
        assertThat(ShowService.parseStartAt("2026-12-20T19:30:00", kolkata))
                .isEqualTo(Instant.parse("2026-12-20T14:00:00Z"));

        // Spring-forward nonexistent local time in America/New_York: 2026-03-08T02:30:00
        assertThatThrownBy(() -> ShowService.parseStartAt("2026-03-08T02:30:00", newYork))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_LOCAL_TIME");

        // Fall-back ambiguous local time in America/New_York: 2026-11-01T01:30:00
        assertThatThrownBy(() -> ShowService.parseStartAt("2026-11-01T01:30:00", newYork))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("AMBIGUOUS_LOCAL_TIME");

        assertThatThrownBy(() -> ShowService.parseStartAt("not-a-timestamp", kolkata))
                .isInstanceOf(BadRequestException.class)
                .extracting("code").isEqualTo("INVALID_START_TIME");
    }
}
