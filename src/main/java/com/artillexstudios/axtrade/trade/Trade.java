package com.artillexstudios.axtrade.trade;

import com.artillexstudios.axtrade.AxTrade;
import com.artillexstudios.axtrade.api.events.AxTradeAbortEvent;
import com.artillexstudios.axtrade.api.events.AxTradeCompleteEvent;
import com.artillexstudios.axtrade.hooks.currency.CurrencyHook;
import com.artillexstudios.axtrade.trade.logging.TradeLogger;
import com.artillexstudios.axtrade.utils.HistoryUtils;
import com.artillexstudios.axtrade.utils.NumberUtils;
import com.artillexstudios.axtrade.utils.Scheduler;
import com.artillexstudios.axtrade.utils.SoundUtils;
import com.artillexstudios.axtrade.utils.TaxUtils;
import com.artillexstudios.axtrade.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

import static com.artillexstudios.axtrade.AxTrade.CONFIG;
import static com.artillexstudios.axtrade.AxTrade.LANG;
import static com.artillexstudios.axtrade.AxTrade.MESSAGEUTILS;

/**
 * A trade between two players, who may be ticked by different threads on Folia.
 * <p>
 * While the trade is open each offer lives in its owner's gui. Ending it has two parts: the outcome
 * (swap or give back) is decided exactly once, then each side is settled on its own player's thread,
 * which takes the offer out of the gui and hands over whatever that player is owed.
 * Everything that changes the trade holds its monitor.
 */
public class Trade {
    protected final TradePlayer player1;
    protected final TradePlayer player2;
    // the players can no longer change anything
    private volatile boolean ended = false;
    // swap or give back has been chosen
    private boolean decided = false;
    private boolean swapped = false;
    private boolean removalScheduled = false;
    protected volatile long prepTime = System.currentTimeMillis();

    public Trade(Player p1, Player p2) {
        this.player1 = new TradePlayer(this, p1);
        this.player2 = new TradePlayer(this, p2);
        player1.setOtherPlayer(player2);
        player2.setOtherPlayer(player1);
        // only once both guis exist, on folia the players can click before this constructor is done
        player1.getTradeGui().open();
        player2.getTradeGui().open();

        HistoryUtils.writeToHistory(String.format("Started: %s - %s", player1.getPlayer().getName(), player2.getPlayer().getName()));
    }

    // both guis are redrawn on their viewer's thread, after both offers were read on their owner's thread
    public void update() {
        if (ended) return;
        onThread(player1, () -> {
            player1.getTradeGui().snapshotOffer();
            onThread(player2, () -> {
                player2.getTradeGui().snapshotOffer();
                player2.getTradeGui().update();
                onThread(player1, () -> player1.getTradeGui().update());
            });
        });
    }

    void tick() {
        synchronized (this) {
            if (ended || !player1.hasConfirmed() || !player2.hasConfirmed()) return;
            if (player1.getConfirmed() > 1) {
                player1.tick();
                player2.tick();
                return;
            }
            ended = true;
        }
        exchange();
    }

    public void complete() {
        synchronized (this) {
            if (ended) return;
            ended = true;
        }
        exchange();
    }

    /**
     * Cancels an open trade. Does nothing once the trade is ending.
     */
    public void abort() {
        synchronized (this) {
            if (ended) return;
            decideGiveBack();
        }
        finishAbort();
    }

    /**
     * @param force also cancel a completion that has not swapped yet
     */
    public void abort(boolean force) {
        if (!force) {
            abort();
            return;
        }
        if (decideGiveBack()) finishAbort();
    }

    /**
     * The player is disconnecting: everything they are owed has to be in their inventory before it is saved.
     * Must run on their thread.
     */
    public void leave(Player player) {
        abort(true);
        settle(player1.getPlayer().equals(player) ? player1 : player2);
    }

    /**
     * The player is dying, so their offer goes wherever the rest of their inventory goes.
     */
    public void death(PlayerDeathEvent event) {
        Player player = event.getEntity();
        TradePlayer side = player1.getPlayer().equals(player) ? player1 : player2;
        boolean aborted = decideGiveBack();

        collect(side);
        List<ItemStack> items;
        synchronized (this) {
            items = new ArrayList<>(side.owedItems);
            side.owedItems.clear();
        }
        if (event.getKeepInventory()) {
            for (ItemStack item : items) {
                event.getDrops().addAll(player.getInventory().addItem(item).values());
            }
        } else {
            event.getDrops().addAll(items);
            // closing the window would put this into the inventory after the drops were already listed
            ItemStack cursor = player.getItemOnCursor();
            if (!cursor.getType().isAir()) {
                event.getDrops().add(cursor.clone());
                player.setItemOnCursor(null);
            }
        }

        if (aborted) finishAbort();
        else removeIfSettled();
    }

    /**
     * Server stop or plugin disable: nothing can be scheduled anymore, so both sides are settled right here.
     */
    public void shutdown() {
        decideGiveBack();
        for (TradePlayer side : List.of(player1, player2)) {
            Player player = side.getPlayer();
            try {
                collect(side);
                deliver(side);
            } catch (Exception ex) {
                log("Could not return the trade offer of " + player.getName(), ex);
            }
            try {
                close(player);
            } catch (Exception ex) {
                log("Could not close the trade window of " + player.getName(), ex);
            }
        }
    }

    public long getPrepTime() {
        return prepTime;
    }

    public TradePlayer getPlayer1() {
        return player1;
    }

    public TradePlayer getPlayer2() {
        return player2;
    }

    public Player getOtherPlayer(Player player) {
        return player1.getPlayer().equals(player) ? player2.getPlayer() : player1.getPlayer();
    }

    public boolean isEnded() {
        return ended;
    }

    private synchronized boolean isDecided() {
        return decided;
    }

    private synchronized boolean decideGiveBack() {
        if (decided) return false;
        decided = true;
        ended = true;
        for (TradePlayer side : List.of(player1, player2)) {
            if (side.offer != null) {
                side.owedItems.addAll(side.offer);
                side.offer.clear();
            }
            side.takenMoney.forEach((hook, amount) -> side.owedMoney.add(new Payment(hook, amount, null, amount)));
            side.takenMoney.clear();
        }
        return true;
    }

    private void finishAbort() {
        AxTradeAbortEvent event = new AxTradeAbortEvent(this);
        Bukkit.getPluginManager().callEvent(event);

        HistoryUtils.writeToHistory(String.format("Aborted: %s - %s", player1.getPlayer().getName(), player2.getPlayer().getName()));
        MESSAGEUTILS.sendLang(player1.getPlayer(), "trade.aborted", Map.of("%player%", player2.getPlayer().getName()));
        MESSAGEUTILS.sendLang(player2.getPlayer(), "trade.aborted", Map.of("%player%", player1.getPlayer().getName()));
        SoundUtils.playSound(player1.getPlayer(), "aborted");
        SoundUtils.playSound(player2.getPlayer(), "aborted");

        settle(player1);
        settle(player2);
    }

    // takes the offer out of the gui, once
    private synchronized void collect(TradePlayer side) {
        if (side.offer != null) return;
        side.offer = side.getTradeGui().takeItems();
        if (decided && !swapped) {
            side.owedItems.addAll(side.offer);
            side.offer.clear();
        }
    }

    private void settle(TradePlayer side) {
        onThread(side, () -> {
            collect(side);
            close(side.getPlayer());
            deliver(side);
        });
    }

    private void close(Player player) {
        // the player might be in the currency editor dialog
        player.closeDialog();
        player.closeInventory();
        player.updateInventory();
    }

    private void exchange() {
        onThread(player1, () -> {
            collect(player1);
            close(player1.getPlayer());
            onThread(player2, () -> {
                collect(player2);
                close(player2.getPlayer());
                onThread(player1, this::pay);
            });
        });
    }

    private void pay() {
        if (isDecided()) return;
        if (player1.getPlayer().isDead() || player2.getPlayer().isDead() || !canPay(player1) || !canPay(player2)) {
            abort(true);
            return;
        }

        AxTradeCompleteEvent event = new AxTradeCompleteEvent(this);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            abort(true);
            return;
        }

        withdraw(player1, player1.getCurrencies().entrySet().iterator(), () ->
                withdraw(player2, player2.getCurrencies().entrySet().iterator(), this::swap));
    }

    private boolean canPay(TradePlayer side) {
        for (Map.Entry<CurrencyHook, Double> entry : side.getCurrencies().entrySet()) {
            if (entry.getKey().getBalance(side.getPlayer().getUniqueId()) < entry.getValue()) return false;
        }
        return true;
    }

    // takes the currencies one by one on the payer's thread, then runs done
    private void withdraw(TradePlayer payer, Iterator<Map.Entry<CurrencyHook, Double>> left, Runnable done) {
        onThread(payer, () -> {
            if (isDecided()) return;
            if (!left.hasNext()) {
                done.run();
                return;
            }

            Map.Entry<CurrencyHook, Double> entry = left.next();
            CurrencyHook hook = entry.getKey();
            double amount = entry.getValue();
            hook.takeBalance(payer.getPlayer().getUniqueId(), amount).whenComplete((success, error) -> {
                if (error != null) log("Could not take " + hook.getName() + " from " + payer.getPlayer().getName(), error);
                if (!Boolean.TRUE.equals(success)) {
                    abort(true);
                    return;
                }

                boolean aborted;
                synchronized (this) {
                    aborted = decided;
                    if (aborted) payer.owedMoney.add(new Payment(hook, amount, null, amount));
                    else payer.takenMoney.put(hook, amount);
                }
                if (aborted) onThread(payer, () -> deliver(payer));
                else withdraw(payer, left, done);
            });
        });
    }

    private void swap() {
        List<ItemStack> items1;
        List<ItemStack> items2;
        Map<CurrencyHook, Double> money1;
        Map<CurrencyHook, Double> money2;
        synchronized (this) {
            if (decided) return;
            decided = true;
            swapped = true;

            items1 = new ArrayList<>(player1.offer);
            items2 = new ArrayList<>(player2.offer);
            player1.offer.clear();
            player2.offer.clear();
            player2.owedItems.addAll(items1);
            player1.owedItems.addAll(items2);

            money1 = Map.copyOf(player1.takenMoney);
            money2 = Map.copyOf(player2.takenMoney);
            player1.takenMoney.clear();
            player2.takenMoney.clear();
            money1.forEach((hook, amount) -> player2.owedMoney.add(new Payment(hook, TaxUtils.getTotalAfterTax(amount, hook), player1, amount)));
            money2.forEach((hook, amount) -> player1.owedMoney.add(new Payment(hook, TaxUtils.getTotalAfterTax(amount, hook), player2, amount)));
        }

        try {
            TradeLogger.logTrade(player1.getPlayer(), money1, items1, player2.getPlayer(), money2, items2);
            announceSwap(money1, items1, money2, items2);
        } finally {
            settle(player1);
            settle(player2);
        }
    }

    private void announceSwap(Map<CurrencyHook, Double> money1, List<ItemStack> items1, Map<CurrencyHook, Double> money2, List<ItemStack> items2) {
        Player first = player1.getPlayer();
        Player second = player2.getPlayer();
        MESSAGEUTILS.sendLang(first, "trade.completed", Map.of("%player%", second.getName()));
        MESSAGEUTILS.sendLang(second, "trade.completed", Map.of("%player%", first.getName()));
        SoundUtils.playSound(first, "completed");
        SoundUtils.playSound(second, "completed");

        List<String> currencies1 = describeCurrencies(first, second, money1);
        List<String> currencies2 = describeCurrencies(second, first, money2);
        List<String> itemNames1 = describeItems(first, second, items1);
        List<String> itemNames2 = describeItems(second, first, items2);

        HistoryUtils.writeToHistory(
                String.format("%s: [Currencies: %s] [Items: %s] | %s: [Currencies: %s] [Items: %s]",
                        first.getName(),
                        currencies1.isEmpty() ? "---" : String.join(", ", currencies1),
                        itemNames1.isEmpty() ? "---" : String.join(", ", itemNames1),
                        second.getName(),
                        currencies2.isEmpty() ? "---" : String.join(", ", currencies2),
                        itemNames2.isEmpty() ? "---" : String.join(", ", itemNames2)
                )
        );
    }

    private List<String> describeCurrencies(Player giver, Player receiver, Map<CurrencyHook, Double> money) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<CurrencyHook, Double> entry : money.entrySet()) {
            double amountAfterTax = TaxUtils.getTotalAfterTax(entry.getValue(), entry.getKey());

            String currencyName = Utils.getFormattedCurrency(entry.getKey());
            String fullCurrencyAmount = NumberUtils.formatNumber(entry.getValue());
            String taxedCurrencyAmount = NumberUtils.formatNumber(amountAfterTax);

            if (amountAfterTax == entry.getValue()) {
                lines.add(currencyName + ": " + taxedCurrencyAmount);
            } else {
                lines.add(currencyName + ": " + taxedCurrencyAmount + " (+ tax: " + NumberUtils.formatNumber(entry.getValue() - amountAfterTax) + ")");
            }

            if (CONFIG.getBoolean("enable-trade-summaries")) {
                MESSAGEUTILS.sendFormatted(receiver, LANG.getString("summary.get.currency"), Map.of("%amount%", taxedCurrencyAmount, "%currency%", currencyName));
                MESSAGEUTILS.sendFormatted(giver, LANG.getString("summary.give.currency"), Map.of("%amount%", fullCurrencyAmount, "%currency%", currencyName));
            }
        }
        return lines;
    }

    private List<String> describeItems(Player giver, Player receiver, List<ItemStack> items) {
        List<String> lines = new ArrayList<>();
        for (ItemStack item : items) {
            String itemName = Utils.getFormattedItemName(item);
            int amount = item.getAmount();
            lines.add(amount + "x " + itemName);
            if (CONFIG.getBoolean("enable-trade-summaries")) {
                MESSAGEUTILS.sendFormatted(giver, LANG.getString("summary.give.item"), Map.of("%amount%", "" + amount, "%item%", itemName));
                MESSAGEUTILS.sendFormatted(receiver, LANG.getString("summary.get.item"), Map.of("%amount%", "" + amount, "%item%", itemName));
            }
        }
        return lines;
    }

    // hands over everything this player is owed, must run on their thread
    private void deliver(TradePlayer side) {
        List<ItemStack> items;
        List<Payment> payments;
        synchronized (this) {
            items = new ArrayList<>(side.owedItems);
            payments = new ArrayList<>(side.owedMoney);
            side.owedItems.clear();
            side.owedMoney.clear();
        }

        Player player = side.getPlayer();
        giveItems(player, items);
        for (Payment payment : payments) {
            give(player, payment);
        }
        removeIfSettled();
    }

    private void giveItems(Player player, List<ItemStack> items) {
        // a dead player's inventory is discarded on respawn
        boolean dead = player.isDead();
        for (ItemStack item : items) {
            if (dead) {
                drop(player.getLocation(), item);
                continue;
            }
            for (ItemStack left : player.getInventory().addItem(item.clone()).values()) {
                drop(player.getLocation(), left);
            }
        }
    }

    private void drop(Location location, ItemStack item) {
        try {
            location.getWorld().dropItem(location, item);
        } catch (Exception ex) {
            log("Could not drop " + item + " at " + location, ex);
        }
    }

    private void give(Player receiver, Payment payment) {
        CurrencyHook hook = payment.hook();
        try {
            hook.giveBalance(receiver.getUniqueId(), payment.amount()).whenComplete((success, error) -> {
                if (!Boolean.TRUE.equals(success)) paymentFailed(receiver, payment, error);
            });
        } catch (Exception ex) {
            paymentFailed(receiver, payment, ex);
        }
    }

    // the money goes back to the payer, so it is never just gone
    private void paymentFailed(Player receiver, Payment payment, Throwable error) {
        TradePlayer payer = payment.payer();
        log("Could not give " + payment.amount() + " " + payment.hook().getName() + " to " + receiver.getName()
                + (payer == null ? ", it has to be restored manually" : ", returning " + payment.paid() + " to " + payer.getPlayer().getName()), error);
        if (payer == null) return;

        synchronized (this) {
            payer.owedMoney.add(new Payment(payment.hook(), payment.paid(), null, payment.paid()));
        }
        onThread(payer, () -> deliver(payer));
    }

    private void removeIfSettled() {
        synchronized (this) {
            if (removalScheduled || !decided || !settled(player1) || !settled(player2)) return;
            removalScheduled = true;
        }
        if (AxTrade.getInstance().isEnabled()) Scheduler.runLater(() -> Trades.removeTrade(this), 1);
        else Trades.removeTrade(this);
    }

    private boolean settled(TradePlayer side) {
        return side.offer != null && side.owedItems.isEmpty() && side.owedMoney.isEmpty();
    }

    // runs inline if this thread owns the player, which is always the case when both are in one region
    private void onThread(TradePlayer side, Runnable task) {
        Runnable guarded = () -> {
            try {
                task.run();
            } catch (Exception ex) {
                log("Trade between " + player1.getPlayer().getName() + " and " + player2.getPlayer().getName() + " failed", ex);
                abort(true);
            }
        };

        Player player = side.getPlayer();
        if (Bukkit.isOwnedByCurrentRegion(player) || !AxTrade.getInstance().isEnabled()) {
            guarded.run();
        } else if (!Scheduler.run(player, guarded, () -> gone(side))) {
            gone(side);
        }
    }

    // the player left without the quit event reaching this trade, their things are dropped where they were
    private void gone(TradePlayer side) {
        abort(true);
        Location location = side.getPlayer().getLocation();
        Scheduler.runAt(location, () -> {
            collect(side);
            List<ItemStack> items;
            List<Payment> payments;
            synchronized (this) {
                items = new ArrayList<>(side.owedItems);
                payments = new ArrayList<>(side.owedMoney);
                side.owedItems.clear();
                side.owedMoney.clear();
            }
            items.forEach(item -> drop(location, item));
            payments.forEach(payment -> give(side.getPlayer(), payment));
            removeIfSettled();
        });
    }

    private static void log(String message, Throwable error) {
        AxTrade.getInstance().getLogger().log(Level.SEVERE, message, error);
    }

    // amount is what the receiver gets, paid is what the payer (null for refunds) gave up for it
    record Payment(CurrencyHook hook, double amount, TradePlayer payer, double paid) {
    }
}
