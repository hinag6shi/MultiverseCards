package ru.himukai.multiversecards.wiki;

import java.util.Optional;

@FunctionalInterface
public interface CharacterInfoService {
    Optional<CharacterInfo> find(String characterName);
}
