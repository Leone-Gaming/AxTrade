package com.artillexstudios.axtrade.trade.logging;

import com.artillexstudios.axtrade.AxTrade;
import com.artillexstudios.axtrade.hooks.currency.CurrencyHook;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public class TradeLogger {

    private TradeLogger() {}

    /**
     * Logs a trade that went through. The offers are copied right away, only the database runs async.
     */
    public static void logTrade(Player playerOne, Map<CurrencyHook, Double> moneyOne, List<ItemStack> itemsOne,
                                Player playerTwo, Map<CurrencyHook, Double> moneyTwo, List<ItemStack> itemsTwo) {
        List<TradeItem> offerOne = TradeResult.toTradeItems(moneyOne, itemsOne);
        List<TradeItem> offerTwo = TradeResult.toTradeItems(moneyTwo, itemsTwo);

        TradeLog tradeLog = new TradeLog(
                UUID.randomUUID(),
                playerOne.getUniqueId(),
                playerTwo.getUniqueId(),
                System.currentTimeMillis(),
                new TradeResult(offerOne, offerTwo),
                new TradeResult(offerTwo, offerOne)
        );

        CompletableFuture.runAsync(tradeLog::insert).exceptionally(ex -> {
            AxTrade.getInstance().getLogger().log(Level.WARNING, "Failed to log trade", ex);
            return null;
        });
    }
}
