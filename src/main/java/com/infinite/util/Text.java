package com.infinite.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.ArrayList;
import java.util.List;

/** MiniMessage helpers. Item text is rendered with italics disabled for a clean look. */
public final class Text {
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Text() {}

    public static Component mm(String s, TagResolver... r) {
        return MM.deserialize(s, r);
    }

    public static Component item(String s, TagResolver... r) {
        return MM.deserialize(s, r).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static List<Component> lore(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String l : lines) out.add(item(l));
        return out;
    }

    public static String escape(String s) {
        return MM.escapeTags(s);
    }

    public static String strip(String s) {
        return MM.stripTags(s);
    }

    /** Text progress bar like ▮▮▮▮▯▯▯▯ */
    public static String bar(double fraction, int width, String full, String empty) {
        fraction = Math.max(0, Math.min(1, Double.isNaN(fraction) ? 0 : fraction));
        int filled = (int) Math.round(fraction * width);
        return full + "|".repeat(filled) + empty + "|".repeat(width - filled);
    }
}
