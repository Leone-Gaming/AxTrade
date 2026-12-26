package com.artillexstudios.axtrade.trade.logging;

import com.artillexstudios.axtrade.hooks.currency.CurrencyHook;
import com.artillexstudios.axtrade.hooks.currency.ExperienceHook;
import com.artillexstudios.axtrade.hooks.currency.VaultHook;
import com.artillexstudios.axtrade.trade.logging.type.CurrencyTradeItem;
import com.artillexstudios.axtrade.trade.logging.type.ItemStackTradeItem;

import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class TradeResult {

    private final List<TradeItem> given;
    private final List<TradeItem> received;

    public TradeResult(List<TradeItem> given, List<TradeItem> received) {
        this.given = given;
        this.received = received;
    }

    /**
     * What one player offered, only the currencies known to {@link CurrencyTradeItem} are included
     */
    static List<TradeItem> toTradeItems(Map<CurrencyHook, Double> currencies, List<ItemStack> items) {
        List<TradeItem> offer = new ArrayList<>();
        currencies.forEach((hook, amount) -> {
            if (hook instanceof VaultHook) {
                offer.add(new CurrencyTradeItem(CurrencyTradeItem.CurrencyType.ECONOMY, amount));
            } else if (hook instanceof ExperienceHook) {
                offer.add(new CurrencyTradeItem(CurrencyTradeItem.CurrencyType.EXPERIENCE, amount));
            }
        });
        for (ItemStack item : items) {
            offer.add(new ItemStackTradeItem(item.clone()));
        }
        return offer;
    }

    public List<TradeItem> received() {
        return received;
    }

    public List<TradeItem> given() {
        return given;
    }

    public void insert(TradeLog parent, Connection conn) {
        final String sql = "INSERT INTO trade_items(trade_log_id, type, direction, item, quantity) VALUES(?, ?, ?, ?, ?)";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            for (TradeItem item : given) {
                statement.setString(1, parent.tradeId().toString());
                statement.setString(2, item.itemType().name());
                statement.setString(3, TradeDirection.GIVEN.name());
                statement.setString(4, item.serialize());
                statement.setDouble(5, item.amount());

                statement.addBatch(); // Add to batch for performance
            }

            for (TradeItem item : received) {
                statement.setString(1, parent.tradeId().toString());
                statement.setString(2, item.itemType().name());
                statement.setString(3, TradeDirection.RECEIVED.name());
                statement.setString(4, item.serialize());
                statement.setDouble(5, item.amount());

                statement.addBatch();
            }

            statement.executeBatch(); // Execute batch insert
        } catch (SQLException e) {
            throw new RuntimeException("Error inserting trade results", e);
        }
    }


    public enum TradeDirection {

        GIVEN,
        RECEIVED

    }

}
