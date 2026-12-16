package ru.himukai.multiversecards.wiki;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Fetches a short character article only when the player opens its information screen. */
public final class MediaWikiCharacterInfoService implements CharacterInfoService {
    private static final long TTL_MILLIS = Duration.ofHours(6).toMillis();
    private static final int MAX_RESPONSE_BYTES = 1_000_000;
    private static final Map<String, Article> ARTICLES = Map.of(
            "hello kitty", new Article("Hello Kitty", null),
            "kuromi", new Article("Kuromi", null),
            "my melody", new Article("My Melody (character)", null),
            "cinnamoroll", new Article("Cinnamoroll", null),
            "purin", new Article("Pompompurin", null),
            "badtz", new Article("List of Sanrio characters", "Badtz-Maru"),
            "keroppi", new Article("List of Sanrio characters", "Keroppi")
    );

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final Duration timeout;
    private final long ttlMillis;
    private final java.util.function.LongSupplier clock;
    private final Map<String, URI> endpoints;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public MediaWikiCharacterInfoService() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                        .followRedirects(HttpClient.Redirect.NEVER).build(),
                new ObjectMapper(), Duration.ofSeconds(5), TTL_MILLIS, System::currentTimeMillis,
                Map.of("ru", URI.create("https://ru.wikipedia.org/w/api.php"),
                        "en", URI.create("https://en.wikipedia.org/w/api.php")));
    }

    MediaWikiCharacterInfoService(HttpClient client, ObjectMapper mapper, Duration timeout,
                                  long ttlMillis, java.util.function.LongSupplier clock, Map<String, URI> endpoints) {
        this.client = client;
        this.mapper = mapper;
        this.timeout = timeout;
        this.ttlMillis = ttlMillis;
        this.clock = clock;
        this.endpoints = Map.copyOf(endpoints);
    }

    @Override public Optional<CharacterInfo> find(String characterName) {
        if (characterName == null || characterName.isBlank() || characterName.length() > 80) return Optional.empty();
        String key = characterName.strip().toLowerCase(Locale.ROOT);
        Cached cached = cache.get(key);
        if (cached != null && cached.expiresAt() > clock.getAsLong()) return cached.info();
        Article article = ARTICLES.get(key);
        if (article == null) return Optional.empty();

        Optional<CharacterInfo> found = lookup("ru", article).or(() -> lookup("en", article));
        cache.put(key, new Cached(found, clock.getAsLong() + ttlMillis));
        return found;
    }

    private Optional<CharacterInfo> lookup(String language, Article article) {
        String query = "action=query&prop=extracts%7Cinfo&explaintext=1&exchars=40000&inprop=url"
                + "&format=json&formatversion=2&redirects=1&titles="
                + URLEncoder.encode(article.title(), StandardCharsets.UTF_8);
        URI base = endpoints.get(language);
        URI endpoint = URI.create(base + (base.toString().contains("?") ? "&" : "?") + query);
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("User-Agent", "MultiverseCards/1.0 (character information)")
                .header("Accept", "application/json").GET().build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) return Optional.empty();
            byte[] body;
            try (InputStream stream = response.body()) {
                body = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
            }
            if (body.length > MAX_RESPONSE_BYTES) return Optional.empty();
            JsonNode pages = mapper.readTree(body).path("query").path("pages");
            if (!pages.isArray() || pages.isEmpty()) return Optional.empty();
            JsonNode page = pages.get(0);
            String extract = page.path("extract").asText();
            String source = page.path("fullurl").asText();
            if (page.has("missing") || extract.isBlank() || source.isBlank()) return Optional.empty();
            if (article.keyword() != null) {
                extract = paragraphFor(extract, article.keyword());
                if (extract.isBlank()) return Optional.empty();
            } else {
                extract = truncate(extract);
            }
            return Optional.of(new CharacterInfo(page.path("title").asText(), extract, URI.create(source), language));
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private static String paragraphFor(String text, String keyword) {
        String lower = text.toLowerCase(Locale.ROOT);
        int at = lower.indexOf(keyword.toLowerCase(Locale.ROOT));
        if (at < 0) return "";
        int start = text.lastIndexOf("\n\n", at);
        start = start < 0 ? Math.max(0, at - 240) : start + 2;
        int end = text.indexOf("\n\n", at);
        end = end < 0 ? Math.min(text.length(), start + 900) : end;
        return truncate(text.substring(start, end).strip());
    }

    private static String truncate(String text) {
        if (text.length() <= 900) return text.strip();
        int end = text.lastIndexOf(' ', 900);
        return text.substring(0, end > 500 ? end : 900).strip() + "…";
    }

    private record Article(String title, String keyword) { }
    private record Cached(Optional<CharacterInfo> info, long expiresAt) { }
}
