package com.cinepulse.tmdb;

import com.cinepulse.common.BadRequestException;
import com.cinepulse.config.AppProperties;
import com.cinepulse.tmdb.TmdbDtos.TmdbCastDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieDetailDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbMovieSummaryDto;
import com.cinepulse.tmdb.TmdbDtos.TmdbStatusDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side TMDB API v3 client with in-memory TTL caching and strict fallback when credentials are unset.
 */
@Service
@Profile("!foundation-smoke")
public class TmdbClient {

    private static final Logger log = LoggerFactory.getLogger(TmdbClient.class);
    private static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "now_playing", "upcoming", "popular", "top_rated", "trending"
    );
    private static final int MAX_CACHE_ENTRIES = 200;

    private final AppProperties appProperties;
    private final JsonMapper jsonMapper;
    private final Map<String, CacheEntry<?>> cache = new ConcurrentHashMap<>();
    private volatile HttpClient httpClient;

    public TmdbClient(AppProperties appProperties, JsonMapper jsonMapper) {
        this.appProperties = appProperties;
        this.jsonMapper = jsonMapper;
    }

    private HttpClient getHttpClient() {
        HttpClient client = this.httpClient;
        if (client == null) {
            synchronized (this) {
                client = this.httpClient;
                if (client == null) {
                    client = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(5))
                            .build();
                    this.httpClient = client;
                }
            }
        }
        return client;
    }

    public boolean isConfigured() {
        return appProperties.tmdb() != null && appProperties.tmdb().isConfigured();
    }

    public TmdbStatusDto getStatus() {
        boolean configured = isConfigured();
        String imageBase = appProperties.tmdb() != null
                ? appProperties.tmdb().imageBaseUrl()
                : "https://image.tmdb.org/t/p";
        return new TmdbStatusDto(configured, imageBase, configured ? "LIVE" : "FALLBACK_DEMO");
    }

    public List<TmdbMovieSummaryDto> getMoviesByCategory(String category, int page, String region) {
        String normalized = category == null ? "now_playing" : category.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_CATEGORIES.contains(normalized)) {
            throw new BadRequestException(
                    "INVALID_TMDB_CATEGORY",
                    "category must be one of now_playing, upcoming, popular, top_rated, trending"
            );
        }
        int safePage = Math.max(1, Math.min(page, 20));
        String safeRegion = StringUtils.hasText(region) ? region.trim().toUpperCase(Locale.ROOT) : "IN";

        if (!isConfigured()) {
            return List.of();
        }

        String path = "trending".equals(normalized)
                ? "/trending/movie/week?language=en-US&page=" + safePage
                : "/movie/" + normalized + "?language=en-US&page=" + safePage + "&region=" + encode(safeRegion);

        return getCachedOrFetch("cat:" + normalized + ":" + safePage + ":" + safeRegion, () -> {
            JsonNode root = executeGet(path);
            return parseMovieList(root);
        }, List.of());
    }

    public List<TmdbMovieSummaryDto> searchMovies(String query, int page) {
        if (!StringUtils.hasText(query)) {
            return List.of();
        }
        if (!isConfigured()) {
            return List.of();
        }
        String trimmed = query.trim();
        int safePage = Math.max(1, Math.min(page, 10));
        String path = "/search/movie?language=en-US&include_adult=false&page="
                + safePage + "&query=" + encode(trimmed);

        return getCachedOrFetch("search:" + trimmed.toLowerCase(Locale.ROOT) + ":" + safePage, () -> {
            JsonNode root = executeGet(path);
            return parseMovieList(root);
        }, List.of());
    }

    public Optional<TmdbMovieDetailDto> getMovieDetail(long tmdbId) {
        if (tmdbId <= 0) {
            throw new BadRequestException("INVALID_TMDB_ID", "tmdbId must be positive");
        }
        if (!isConfigured()) {
            return Optional.empty();
        }
        String path = "/movie/" + tmdbId + "?language=en-US&append_to_response=credits,videos,release_dates";
        return getCachedOrFetch("detail:" + tmdbId, () -> {
            JsonNode root = executeGet(path);
            if (root == null || root.isMissingNode() || !root.hasNonNull("id")) {
                return Optional.empty();
            }
            return Optional.of(parseMovieDetail(root));
        }, Optional.empty());
    }

    private <T> T getCachedOrFetch(String key, ThrowingSupplier<T> supplier, T fallback) {
        Instant now = Instant.now();
        CacheEntry<?> existing = cache.get(key);
        if (existing != null && existing.expiresAt().isAfter(now)) {
            @SuppressWarnings("unchecked")
            T value = (T) existing.value();
            return value;
        }
        try {
            T fresh = supplier.get();
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear();
            }
            int ttlMinutes = appProperties.tmdb().cacheTtlMinutes();
            cache.put(key, new CacheEntry<>(fresh, now.plus(Duration.ofMinutes(ttlMinutes))));
            return fresh;
        } catch (Exception ex) {
            log.warn("TMDB request failed for key={}: {}", key, ex.getMessage());
            return fallback;
        }
    }

    private JsonNode executeGet(String pathAndQuery) throws Exception {
        AppProperties.Tmdb tmdb = appProperties.tmdb();
        String baseUrl = tmdb.baseUrl().replaceAll("/+$", "");
        String fullUrl = baseUrl + pathAndQuery;

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .GET();

        if (StringUtils.hasText(tmdb.readAccessToken())) {
            reqBuilder.uri(URI.create(fullUrl))
                    .header("Authorization", "Bearer " + tmdb.readAccessToken().trim());
        } else {
            String sep = fullUrl.contains("?") ? "&" : "?";
            reqBuilder.uri(URI.create(fullUrl + sep + "api_key=" + encode(tmdb.apiKey().trim())));
        }

        HttpRequest request = reqBuilder.build();
        int maxAttempts = 3;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            HttpResponse<String> response = getHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return jsonMapper.readTree(response.body());
            }
            if ((status == 429 || status >= 500) && attempt < maxAttempts) {
                long backoffMs = 250L * attempt;
                Thread.sleep(backoffMs);
                continue;
            }
            throw new IllegalStateException("TMDB returned HTTP " + status);
        }
        throw new IllegalStateException("TMDB request exhausted retries");
    }

    private List<TmdbMovieSummaryDto> parseMovieList(JsonNode root) {
        if (root == null || !root.has("results") || !root.get("results").isArray()) {
            return List.of();
        }
        List<TmdbMovieSummaryDto> items = new ArrayList<>();
        for (JsonNode node : root.get("results")) {
            long id = node.path("id").asLong(0);
            String title = node.path("title").asString("");
            if (id <= 0 || title.isBlank()) {
                continue;
            }
            String posterPath = textOrNull(node.get("poster_path"));
            String backdropPath = textOrNull(node.get("backdrop_path"));
            List<Integer> genreIds = new ArrayList<>();
            if (node.has("genre_ids") && node.get("genre_ids").isArray()) {
                for (JsonNode g : node.get("genre_ids")) {
                    genreIds.add(g.asInt());
                }
            }
            items.add(new TmdbMovieSummaryDto(
                    id,
                    title,
                    node.path("overview").asString(""),
                    posterPath,
                    toImageUrl("w500", posterPath),
                    backdropPath,
                    toImageUrl("w1280", backdropPath),
                    node.path("release_date").asString(""),
                    node.path("vote_average").asDouble(0.0),
                    node.path("vote_count").asInt(0),
                    node.path("original_language").asString("en"),
                    genreIds
            ));
        }
        return items;
    }

    private TmdbMovieDetailDto parseMovieDetail(JsonNode node) {
        String posterPath = textOrNull(node.get("poster_path"));
        String backdropPath = textOrNull(node.get("backdrop_path"));

        List<String> genres = new ArrayList<>();
        if (node.has("genres") && node.get("genres").isArray()) {
            for (JsonNode g : node.get("genres")) {
                String name = g.path("name").asString("");
                if (!name.isBlank()) {
                    genres.add(name);
                }
            }
        }

        List<TmdbCastDto> cast = new ArrayList<>();
        JsonNode crewArray = node.path("credits").path("crew");
        if (crewArray.isArray()) {
            for (JsonNode c : crewArray) {
                if ("Director".equalsIgnoreCase(c.path("job").asString(""))) {
                    String profilePath = textOrNull(c.get("profile_path"));
                    cast.add(new TmdbCastDto(
                            c.path("id").asLong(0),
                            c.path("name").asString(""),
                            "Director",
                            toImageUrl("w185", profilePath),
                            0,
                            "DIRECTOR"
                    ));
                    break;
                }
            }
        }
        JsonNode castArray = node.path("credits").path("cast");
        if (castArray.isArray()) {
            int count = 0;
            for (JsonNode c : castArray) {
                if (count >= 10) {
                    break;
                }
                String profilePath = textOrNull(c.get("profile_path"));
                cast.add(new TmdbCastDto(
                        c.path("id").asLong(0),
                        c.path("name").asString(""),
                        c.path("character").asString(""),
                        toImageUrl("w185", profilePath),
                        count + 1,
                        "ACTOR"
                ));
                count++;
            }
        }

        List<String> spokenLanguages = new ArrayList<>();
        if (node.has("spoken_languages") && node.get("spoken_languages").isArray()) {
            for (JsonNode l : node.get("spoken_languages")) {
                String iso = l.path("iso_639_1").asString("");
                if (!iso.isBlank()) {
                    spokenLanguages.add(iso.toUpperCase(Locale.ROOT));
                }
            }
        }

        String certification = extractIndianCertification(node.path("release_dates"));

        String trailerUrl = null;
        JsonNode videosArray = node.path("videos").path("results");
        if (videosArray.isArray()) {
            for (JsonNode v : videosArray) {
                String site = v.path("site").asString("");
                String type = v.path("type").asString("");
                String key = v.path("key").asString("");
                if ("YouTube".equalsIgnoreCase(site) && "Trailer".equalsIgnoreCase(type) && !key.isBlank()) {
                    trailerUrl = "https://www.youtube.com/watch?v=" + key;
                    break;
                }
            }
        }

        Integer runtime = node.hasNonNull("runtime") && node.get("runtime").asInt(0) > 0
                ? node.get("runtime").asInt()
                : null;

        return new TmdbMovieDetailDto(
                node.path("id").asLong(),
                node.path("title").asString(""),
                node.path("tagline").asString(""),
                node.path("overview").asString(""),
                toImageUrl("w500", posterPath),
                toImageUrl("w1280", backdropPath),
                trailerUrl,
                node.path("release_date").asString(""),
                runtime,
                node.path("vote_average").asDouble(0.0),
                node.path("vote_count").asInt(0),
                node.path("original_language").asString("en"),
                certification,
                genres,
                spokenLanguages,
                cast
        );
    }

    static String extractIndianCertification(JsonNode releaseDatesNode) {
        if (releaseDatesNode == null || !releaseDatesNode.path("results").isArray()) {
            return "UA";
        }
        for (JsonNode country : releaseDatesNode.path("results")) {
            if ("IN".equalsIgnoreCase(country.path("iso_3166_1").asString(""))) {
                JsonNode dates = country.path("release_dates");
                if (dates.isArray()) {
                    for (JsonNode entry : dates) {
                        String cert = entry.path("certification").asString("").trim().toUpperCase(Locale.ROOT);
                        if (!cert.isBlank()) {
                            return switch (cert) {
                                case "U" -> "U";
                                case "UA 7+", "U/A 7+", "UA7+" -> "UA 7+";
                                case "UA 13+", "U/A 13+", "UA13+" -> "UA 13+";
                                case "UA 16+", "U/A 16+", "UA16+" -> "UA 16+";
                                case "A" -> "A";
                                default -> "UA";
                            };
                        }
                    }
                }
            }
        }
        return "UA";
    }

    private String toImageUrl(String size, String path) {
        if (!StringUtils.hasText(path)) {
            return null;
        }
        String base = appProperties.tmdb().imageBaseUrl().replaceAll("/+$", "");
        String normalizedPath = path.startsWith("/") ? path : "/" + path;
        return base + "/" + size + normalizedPath;
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String val = node.asString("");
        return val.isBlank() ? null : val;
    }

    private static String encode(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }

    private record CacheEntry<T>(T value, Instant expiresAt) {
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }
}
