package ru.himukai.multiversecards.wiki;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class CommonsGalleryServiceTest {
    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicLong now = new AtomicLong(100);

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test void parsesLicenseAndCachesUntilTtlExpires() throws Exception {
        startServer(payload(3));
        CommonsGalleryService service = service(100);
        WikiGallery gallery = service.gallery("Hello Kitty");
        assertEquals(3, gallery.images().size());
        assertFalse(gallery.limited());
        assertEquals("CC BY-SA 4.0", gallery.images().getFirst().license());
        assertEquals(1, requests.get());
        service.gallery("hello kitty");
        assertEquals(1, requests.get());
        now.addAndGet(101);
        service.gallery("Hello Kitty");
        assertEquals(2, requests.get());
    }

    @Test void reportsPartialAvailability() throws Exception {
        startServer(payload(2));
        WikiGallery gallery = service(100).gallery("Kuromi");
        assertTrue(gallery.limited());
        assertEquals("Найдено разрешённых изображений: 2 из 3.", gallery.message());
    }

    @Test void rejectsInvalidInputAndHttpErrors() throws Exception {
        startServer("{}", 503);
        CommonsGalleryService service = service(100);
        assertThrows(IllegalArgumentException.class, () -> service.gallery(" "));
        assertThrows(java.io.IOException.class, () -> service.gallery("Kuromi"));
    }

    private CommonsGalleryService service(long ttl) {
        return new CommonsGalleryService(HttpClient.newHttpClient(), new ObjectMapper(),
                URI.create("http://localhost:" + server.getAddress().getPort() + "/api"),
                Duration.ofSeconds(2), ttl, now::get);
    }
    private void startServer(String body) throws Exception { startServer(body, 200); }
    private void startServer(String body, int status) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api", exchange -> {
            requests.incrementAndGet();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }
    private String payload(int count) {
        StringBuilder pages = new StringBuilder();
        for (int i = 1; i <= count; i++) {
            if (i > 1) pages.append(',');
            pages.append("{\"title\":\"File:Kitty").append(i).append(".jpg\",\"imageinfo\":[{")
                    .append("\"thumburl\":\"https://upload.wikimedia.org/kitty").append(i).append(".jpg\",")
                    .append("\"descriptionurl\":\"https://commons.wikimedia.org/wiki/File:Kitty").append(i).append(".jpg\",")
                    .append("\"extmetadata\":{\"Artist\":{\"value\":\"Artist\"},")
                    .append("\"LicenseShortName\":{\"value\":\"CC BY-SA 4.0\"},")
                    .append("\"LicenseUrl\":{\"value\":\"https://creativecommons.org/licenses/by-sa/4.0/\"}}}]} ");
        }
        return "{\"query\":{\"pages\":[" + pages + "]}}";
    }
}
