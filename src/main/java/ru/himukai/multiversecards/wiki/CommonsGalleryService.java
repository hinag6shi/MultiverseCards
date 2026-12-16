package ru.himukai.multiversecards.wiki;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** On-demand, Telegram-independent Wikimedia Commons gallery lookup. */
public final class CommonsGalleryService {
    private static final URI API = URI.create("https://commons.wikimedia.org/w/api.php");
    private static final long DEFAULT_TTL_MILLIS = Duration.ofHours(6).toMillis();
    private static final int MAX_RESPONSE_BYTES = 1_000_000;
    private final HttpClient client;
    private final ObjectMapper mapper;
    private final URI endpoint;
    private final Duration timeout;
    private final long ttlMillis;
    private final LongSupplier clock;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public CommonsGalleryService() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build(),
                new ObjectMapper(), API, Duration.ofSeconds(8), DEFAULT_TTL_MILLIS, System::currentTimeMillis);
    }

    CommonsGalleryService(HttpClient client, ObjectMapper mapper, URI endpoint, Duration timeout,
                          long ttlMillis, LongSupplier clock) {
        this.client = client;
        this.mapper = mapper;
        this.endpoint = endpoint;
        this.timeout = timeout;
        this.ttlMillis = ttlMillis;
        this.clock = clock;
    }

    /** Search Commons when the gallery is opened; results stay cached for the configured TTL. */
    public WikiGallery gallery(String character) throws IOException, InterruptedException {
        if (character == null || character.isBlank() || character.length() > 80) {
            throw new IllegalArgumentException("Character name must contain 1 to 80 characters");
        }
        String key = character.strip().toLowerCase(Locale.ROOT);
        CacheEntry cached = cache.get(key);
        if (cached != null && cached.expiresAt > clock.getAsLong()) return cached.gallery;
        WikiGallery loaded = load(character.strip());
        cache.put(key, new CacheEntry(loaded, clock.getAsLong() + ttlMillis));
        return loaded;
    }

    private WikiGallery load(String character) throws IOException, InterruptedException {
        String query = "action=query&generator=search&gsrnamespace=6&gsrlimit=30&gsrsearch="
                + URLEncoder.encode(character, StandardCharsets.UTF_8)
                + "&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=1280&format=json&formatversion=2";
        URI uri = URI.create(endpoint + (endpoint.toString().contains("?") ? "&" : "?") + query);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("User-Agent", "MultiverseCards/1.0 (character gallery)")
                .header("Accept", "application/json").GET().build();
        HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) throw new IOException("Wikimedia Commons returned HTTP " + response.statusCode());
        byte[] body;
        try (InputStream stream = response.body()) {
            body = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
        }
        if (body.length > MAX_RESPONSE_BYTES) throw new IOException("Wikimedia Commons response exceeded size limit");
        JsonNode root = mapper.readTree(body);
        List<WikiImage> images = new ArrayList<>();
        JsonNode pages = root.path("query").path("pages");
        for (JsonNode page : pages) {
            JsonNode info = page.path("imageinfo").path(0);
            WikiImage image = parse(page, info);
            if (image != null) images.add(image);
            if (images.size() == 3) break;
        }
        String message = images.size() == 3 ? null : "Найдено разрешённых изображений: " + images.size() + " из 3.";
        return new WikiGallery(character, images, message);
    }

    private WikiImage parse(JsonNode page, JsonNode info) {
        String image = info.path("thumburl").asText(info.path("url").asText());
        String description = info.path("descriptionurl").asText();
        JsonNode metadata = info.path("extmetadata");
        String artist = plain(metadata.path("Artist").path("value").asText());
        String license = plain(metadata.path("LicenseShortName").path("value").asText());
        String licenseUrl = metadata.path("LicenseUrl").path("value").asText();
        try {
            URI imageUri = URI.create(image);
            URI descriptionUri = URI.create(description);
            URI licenseUri = URI.create(licenseUrl);
            if (!safeCommons(imageUri) || !safeCommons(descriptionUri) || !safeLicense(licenseUri)
                    || artist.isBlank() || license.isBlank() || !isImage(page.path("title").asText())) return null;
            return new WikiImage(page.path("title").asText().replaceFirst("^File:", ""), imageUri,
                    descriptionUri, artist, license, licenseUri);
        } catch (IllegalArgumentException ex) { return null; }
    }

    private boolean safeCommons(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme()) && "upload.wikimedia.org".equalsIgnoreCase(uri.getHost())
                || "https".equalsIgnoreCase(uri.getScheme()) && "commons.wikimedia.org".equalsIgnoreCase(uri.getHost());
    }
    private boolean safeLicense(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return host.equals("creativecommons.org") || host.equals("www.gnu.org")
                || host.equals("commons.wikimedia.org") || host.equals("artlibre.org");
    }
    private boolean isImage(String title) {
        String lower = title.toLowerCase(Locale.ROOT);
        return lower.matches(".*\\.(jpg|jpeg|png|webp|gif)$");
    }
    private String plain(String value) { return value.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").strip(); }
    private record CacheEntry(WikiGallery gallery, long expiresAt) { }
}
