package com.artillexstudios.axtrade.hooks.other;

import com.artillexstudios.axtrade.AxTrade;
import com.artillexstudios.axtrade.trade.Trade;
import com.artillexstudios.axtrade.trade.Trades;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import static com.artillexstudios.axtrade.AxTrade.TOGGLED;

public class Placeholders extends PlaceholderExpansion {

    @Override
    public @NotNull String getIdentifier() {
        return "axtrade";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", AxTrade.getInstance().getPluginMeta().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return AxTrade.getInstance().getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onPlaceholderRequest(Player player, @NotNull String params) {
        if (params.equals("active_trades")) return "" + Trades.getTrades().size();
        if (player == null) return "";

        return switch (params) {
            case "trading" -> "" + Trades.isTrading(player);
            case "partner" -> {
                Trade trade = Trades.getTrade(player);
                yield trade == null ? "" : trade.getOtherPlayer(player).getName();
            }
            case "enabled" -> "" + !TOGGLED.getBoolean("toggled." + player.getUniqueId(), false);
            default -> null;
        };
    }
}
