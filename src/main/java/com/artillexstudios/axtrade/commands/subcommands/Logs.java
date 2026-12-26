package com.artillexstudios.axtrade.commands.subcommands;

import com.artillexstudios.axtrade.AxTrade;
import com.artillexstudios.axtrade.trade.logging.TradeItem;
import com.artillexstudios.axtrade.trade.logging.TradeLog;
import com.artillexstudios.axtrade.trade.logging.TradeResult;
import com.artillexstudios.axtrade.trade.logging.database.Database;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.leonemc.library.cache.UUIDCache;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public enum Logs {
    INSTANCE;

    private static final int PAGE_SIZE = 5;
    private static final Component SEPARATOR = Component.text("-----------------------------------------", NamedTextColor.GRAY);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("M/d/yyyy h:mma", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    public void execute(Player sender, String target, int page) {
        // the name lookups and the database both block
        CompletableFuture.runAsync(() -> {
            UUID uuid = UUIDCache.INSTANCE.uniqueId(target);
            if (uuid == null) {
                sender.sendMessage(Component.text("Target not found!", NamedTextColor.RED));
                return;
            }
            send(sender, target, uuid, page, Database.getTradeLogs(uuid).join());
        }).exceptionally(ex -> {
            AxTrade.getInstance().getLogger().log(Level.WARNING, "Failed to fetch the trade logs of " + target, ex);
            sender.sendMessage(Component.text("An error occurred while fetching trade logs.", NamedTextColor.RED));
            return null;
        });
    }

    private void send(Player sender, String target, UUID uuid, int page, List<TradeLog> logs) {
        if (logs.isEmpty()) {
            sender.sendMessage(Component.text("No trade logs found for " + target, NamedTextColor.RED));
            return;
        }

        int totalPages = (int) Math.ceil((double) logs.size() / PAGE_SIZE);
        if (page > totalPages) {
            sender.sendMessage(Component.text("Invalid page number. Must be between 1 and " + totalPages, NamedTextColor.RED));
            return;
        }

        TextComponent.Builder message = Component.text()
                .append(SEPARATOR).appendNewline()
                .append(Component.text("Trade logs for ", NamedTextColor.RED))
                .append(Component.text(target, NamedTextColor.WHITE)).appendNewline()
                .append(SEPARATOR).appendNewline();

        int start = (page - 1) * PAGE_SIZE;
        for (TradeLog log : logs.subList(start, Math.min(start + PAGE_SIZE, logs.size()))) {
            UUID other = log.getOther(uuid);
            String name = UUIDCache.INSTANCE.name(other);

            message.append(Component.text(DATE_FORMATTER.format(Instant.ofEpochMilli(log.time())), NamedTextColor.GRAY))
                    .append(Component.text(" - ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("Traded with ", NamedTextColor.GRAY))
                    .append(Component.text(name == null ? other.toString() : name, NamedTextColor.YELLOW)).appendNewline();

            TradeResult result = log.result(uuid);
            for (TradeItem item : result.received()) {
                message.append(Component.text(" + ", NamedTextColor.GREEN)).append(item.display()).appendNewline();
            }
            for (TradeItem item : result.given()) {
                message.append(Component.text(" - ", NamedTextColor.RED)).append(item.display()).appendNewline();
            }
            message.appendNewline();
        }

        message.appendNewline()
                .append(Component.text("You are currently on page ", NamedTextColor.GRAY))
                .append(Component.text(page + "/" + totalPages, NamedTextColor.WHITE)).appendNewline()
                .append(Component.text("Type ", NamedTextColor.GRAY))
                .append(Component.text("/trade logs " + target + " <page>", NamedTextColor.WHITE))
                .append(Component.text(" to navigate between pages", NamedTextColor.GRAY)).appendNewline()
                .append(SEPARATOR);
        sender.sendMessage(message.build());
    }
}
