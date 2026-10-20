package com.artillexstudios.axtrade.trade;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/**
 * Changes the title of an open inventory without reopening it.
 * With PacketEvents installed the full component (fonts, etc.) is sent, otherwise Bukkit's legacy-text setter is used.
 */
public final class TitleUpdater {
    private static PacketTitleUpdater packetUpdater;

    private TitleUpdater() {
    }

    public static void setup() {
        if (packetUpdater == null && Bukkit.getPluginManager().isPluginEnabled("packetevents")) {
            packetUpdater = new PacketTitleUpdater();
        }
    }

    public static void setTitle(Player player, Component title) {
        if (packetUpdater != null && packetUpdater.setTitle(player, title)) return;
        player.getOpenInventory().setTitle(LegacyComponentSerializer.legacySection().serialize(title));
    }
}
