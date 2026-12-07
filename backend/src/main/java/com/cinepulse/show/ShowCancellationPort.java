package com.cinepulse.show;

import com.cinepulse.show.ShowDtos.ShowCancelResponse;

/**
 * Port bridging {@link AdminShowController} in {@code com.cinepulse.show} to post-booking
 * show cancellation orchestration without introducing module dependency cycles.
 */
public interface ShowCancellationPort {

    ShowCancelResponse cancelShow(long actorAdminId, long showId);
}
