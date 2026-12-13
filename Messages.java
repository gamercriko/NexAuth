package com.nexauth;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;

public final class Messages {

    private static final LegacyComponentSerializer LEGACY =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    private final NexAuth plugin;

    public Messages(NexAuth plugin) {
        this.plugin = plugin;
    }

    public static Component color(String text) {
        return LEGACY.deserialize(text);
    }

    /** Raw (still colour-coded) message with {title} and extra {key} placeholders replaced. */
    public String raw(String key, String... placeholders) {
        String text = plugin.getConfig().getString("messages." + key, "&cMissing message: " + key);
        text = text.replace("{title}", plugin.title());
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            text = text.replace("{" + placeholders[i] + "}", placeholders[i + 1]);
        }
        return text;
    }

    public Component get(String key, String... placeholders) {
        return color(raw(key, placeholders));
    }

    public void send(CommandSender to, String key, String... placeholders) {
        to.sendMessage(get(key, placeholders));
    }
}
