package dev.lone.pocketmobs.utils;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

public final class ActionBar {
    private ActionBar() {
    }

    public static void send(Player player, String text) {
        if (player != null && text != null)
            player.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(text));
    }
}
