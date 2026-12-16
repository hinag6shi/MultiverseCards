package ru.himukai.multiversecards.wiki;

import java.util.List;

public record WikiGallery(String character, List<WikiImage> images, String message) {
    public WikiGallery {
        images = List.copyOf(images);
    }

    public boolean limited() {
        return images.size() < 3;
    }
}
