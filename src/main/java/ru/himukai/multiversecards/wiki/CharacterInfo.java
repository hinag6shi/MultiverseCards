package ru.himukai.multiversecards.wiki;

import java.net.URI;
import java.util.Objects;

/** Short, sourced description for a character card. */
public record CharacterInfo(String title, String extract, URI source, String language) {
    public CharacterInfo {
        if (title == null || title.isBlank() || extract == null || extract.isBlank()) {
            throw new IllegalArgumentException("Название и описание персонажа обязательны");
        }
        Objects.requireNonNull(source, "source");
        if (!"https".equalsIgnoreCase(source.getScheme())
                || !("en.wikipedia.org".equalsIgnoreCase(source.getHost())
                || "ru.wikipedia.org".equalsIgnoreCase(source.getHost()))) {
            throw new IllegalArgumentException("Недопустимый источник статьи");
        }
        if (!"en".equals(language) && !"ru".equals(language)) {
            throw new IllegalArgumentException("Неизвестный язык статьи");
        }
    }
}
