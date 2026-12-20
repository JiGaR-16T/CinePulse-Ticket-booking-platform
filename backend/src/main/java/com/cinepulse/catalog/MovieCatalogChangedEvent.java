package com.cinepulse.catalog;

/**
 * Published after a movie is created, reactivated, or imported so upcoming shows
 * can be scheduled immediately without waiting for the nightly cron.
 */
public record MovieCatalogChangedEvent(Long movieId, Long actorUserId) {
}
