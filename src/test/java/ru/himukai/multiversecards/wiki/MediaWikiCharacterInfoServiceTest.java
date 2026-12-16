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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class MediaWikiCharacterInfoServiceTest {
    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicLong now = new AtomicLong(100);

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test void loadsRussianArticleOnDemandAndCachesIt() throws Exception {
        startServer(query -> article("Hello Kitty", "Китти — персонаж Sanrio.",
                "https://ru.wikipedia.org/wiki/Hello_Kitty"));
        var service = service();

        var result = service.find("Hello Kitty").orElseThrow();
        assertEquals("ru", result.language());
        assertEquals("Китти — персонаж Sanrio.", result.extract());
        service.find("hello kitty");
        assertEquals(1, requests.get());
        now.addAndGet(100_001);
        service.find("Hello Kitty");
        assertEquals(2, requests.get());
    }

    @Test void fallsBackToEnglishWhenRussianPageIsMissing() throws Exception {
        startServer(query -> query.contains("lang=ru")
                ? "{\"query\":{\"pages\":[{\"missing\":true,\"title\":\"Kuromi\"}]}}"
                : article("Kuromi", "Kuromi is a Sanrio character.", "https://en.wikipedia.org/wiki/Kuromi"));

        var info = service().find("Kuromi").orElseThrow();

        assertEquals("en", info.language());
        assertEquals("Kuromi is a Sanrio character.", info.extract());
        assertEquals(2, requests.get());
    }

    @Test void extractsTheRelevantParagraphFromCharacterList() throws Exception {
        startServer(query -> article("List of Sanrio characters",
                "Sanrio characters\n\nKeroppi is a frog character.\n\nBadtz-Maru is a penguin character.\n",
                "https://en.wikipedia.org/wiki/List_of_Sanrio_characters"));

        var info = service().find("Badtz").orElseThrow();

        assertTrue(info.extract().contains("Badtz-Maru is a penguin character."));
        assertFalse(info.extract().contains("Keroppi"));
    }

    private MediaWikiCharacterInfoService service() {
        String base = "http://localhost:" + server.getAddress().getPort() + "/api?lang=";
        return new MediaWikiCharacterInfoService(HttpClient.newHttpClient(), new ObjectMapper(),
                Duration.ofSeconds(2), 100_000, now::get, Map.of(
                        "ru", URI.create(base + "ru"), "en", URI.create(base + "en")));
    }

    private void startServer(java.util.function.Function<String, String> responseFactory) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api", exchange -> {
            requests.incrementAndGet();
            String body = responseFactory.apply(exchange.getRequestURI().getRawQuery());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    private static String article(String title, String extract, String url) {
        try {
            var mapper = new ObjectMapper();
            return mapper.writeValueAsString(Map.of("query", Map.of("pages", java.util.List.of(
                    Map.of("title", title, "extract", extract, "fullurl", url)))));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
