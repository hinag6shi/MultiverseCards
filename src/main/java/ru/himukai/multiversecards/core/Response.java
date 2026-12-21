package ru.himukai.multiversecards.core;

import java.util.Objects;
import java.util.List;

/**
 * @param text       что отправляем игроку
 * @param keyboard   кнопки снизу; если их нет, будет {@link Keyboard#NONE}
 * @param renderMode {@link RenderMode#NEW} отправит новое сообщение, {@link RenderMode#UPDATE} попробует обновить старое
 * @param photoResource картинка карточки, если надо отправить фото
 */
public record Response(String text, Keyboard keyboard, RenderMode renderMode, String photoResource,
                       List<String> animationFrames, int animationDelayMillis, int animationResultDelayMillis) {

    public enum RenderMode { NEW, UPDATE }

    public Response {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(renderMode, "renderMode");
        keyboard = keyboard == null ? Keyboard.NONE : keyboard;
        animationFrames = animationFrames == null ? List.of() : List.copyOf(animationFrames);
        if (animationDelayMillis < 0 || animationResultDelayMillis < 0) throw new IllegalArgumentException("Задержки анимации не могут быть отрицательными");
        if (!animationFrames.isEmpty() && (photoResource != null || animationDelayMillis == 0 || animationResultDelayMillis == 0)) {
            throw new IllegalArgumentException("Анимация требует текстового ответа и ненулевой задержки");
        }
    }

    public Response(String text, Keyboard keyboard, RenderMode renderMode) {
        this(text, keyboard, renderMode, null, List.of(), 0, 0);
    }

    public Response(String text, Keyboard keyboard, RenderMode renderMode, String photoResource) {
        this(text, keyboard, renderMode, photoResource, List.of(), 0, 0);
    }

    public static Response text(String text) {
        return new Response(text, Keyboard.NONE, RenderMode.NEW);
    }

    public static Response text(String text, Keyboard keyboard) {
        return new Response(text, keyboard, RenderMode.NEW);
    }

    public static Response update(String text, Keyboard keyboard) {
        return new Response(text, keyboard, RenderMode.UPDATE);
    }

    public static Response animatedUpdate(List<String> frames, int frameDelayMillis, int resultDelayMillis,
                                          String finalText, Keyboard keyboard) {
        if (frames == null || frames.isEmpty()) throw new IllegalArgumentException("Для анимации нужны кадры");
        return new Response(finalText, keyboard, RenderMode.UPDATE, null, frames, frameDelayMillis, resultDelayMillis);
    }

    public static Response photo(String caption, String resource) {
        return new Response(caption, Keyboard.NONE, RenderMode.NEW, Objects.requireNonNull(resource, "resource"));
    }

    public static Response photoWithKeyboard(String caption, String resource, Keyboard keyboard) {
        return new Response(caption, keyboard, RenderMode.NEW, Objects.requireNonNull(resource, "resource"));
    }
}
