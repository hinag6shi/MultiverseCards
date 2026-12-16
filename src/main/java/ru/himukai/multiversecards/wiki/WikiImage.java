package ru.himukai.multiversecards.wiki;

import java.net.URI;

/** A Commons image with the source metadata needed for attribution. */
public record WikiImage(String fileName, URI imageUrl, URI descriptionUrl,
                        String artist, String license, URI licenseUrl) {
    public WikiImage {
        if (fileName == null || fileName.isBlank() || imageUrl == null || descriptionUrl == null
                || artist == null || artist.isBlank() || license == null || license.isBlank()
                || licenseUrl == null) {
            throw new IllegalArgumentException("Commons image must include file and license metadata");
        }
    }
}
