package com.artillexstudios.axtrade.trade;

import com.artillexstudios.axtrade.hooks.HookManager;
import com.artillexstudios.axtrade.hooks.currency.CurrencyHook;
import com.artillexstudios.axtrade.utils.NumberUtils;
import com.artillexstudios.axtrade.utils.SoundUtils;
import com.artillexstudios.axtrade.utils.Utils;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import static com.artillexstudios.axtrade.AxTrade.CONFIG;
import static com.artillexstudios.axtrade.AxTrade.MESSAGEUTILS;

public class TradePlayer {
    private final Player player;
    private TradePlayer otherPlayer;
    private TradeGui tradeGui;
    private final Trade trade;
    private final ConcurrentHashMap<CurrencyHook, Double> currencies = new ConcurrentHashMap<>();

    // confirmed
    // null > not confirmed
    // number > decrease every sec
    private volatile Integer confirmed = null;

    // the state below is only used by Trade once the trade ends, guarded by its monitor
    List<ItemStack> offer; // taken out of the gui
    final List<ItemStack> owedItems = new ArrayList<>(); // to be handed to this player
    final List<Trade.Payment> owedMoney = new ArrayList<>(); // to be paid to this player
    final Map<CurrencyHook, Double> takenMoney = new HashMap<>(); // withdrawn from this player, not swapped yet

    public TradePlayer(Trade trade, Player player) {
        this.player = player;
        this.trade = trade;
    }

    public void setOtherPlayer(TradePlayer otherPlayer) {
        this.otherPlayer = otherPlayer;
        this.tradeGui = new TradeGui(trade, this);
    }

    public Player getPlayer() {
        return player;
    }

    public TradePlayer getOtherPlayer() {
        return otherPlayer;
    }

    public TradeGui getTradeGui() {
        return tradeGui;
    }

    public Integer getConfirmed() {
        return confirmed;
    }

    public boolean hasConfirmed() {
        return confirmed != null;
    }

    public void confirm() {
        synchronized (trade) {
            if (!trade.isEnded()) confirmUnlocked();
        }
    }

    private void confirmUnlocked() {
        for (CurrencyHook currencyHook : HookManager.getCurrency()) {
            Number minimum = (Number) currencyHook.getSettings().getOrDefault("required", 0);
            if (minimum.doubleValue() <= 0) continue;
            if (getCurrency(currencyHook.getName()) + otherPlayer.getCurrency(currencyHook.getName()) < minimum.doubleValue()) {
                MESSAGEUTILS.sendLang(player, "request.below-required-amount", Map.of(
                        "%amount%", NumberUtils.formatNumber(minimum.doubleValue()),
                        "%currency%", Utils.getFormattedCurrency(currencyHook)
                ));
                return;
            }
        }

        this.confirmed = CONFIG.getInt("trade-confirm-seconds", 10);
        trade.update();
        SoundUtils.playSound(player, "accept");
        SoundUtils.playSound(otherPlayer.getPlayer(), "accept");

        getTradeGui().updateTitle();
        otherPlayer.getTradeGui().updateTitle();
    }

    public void cancel() {
        synchronized (trade) {
            if (!trade.isEnded()) cancelUnlocked();
        }
    }

    private void cancelUnlocked() {
        if (confirmed != null) {
            this.confirmed = null;
            otherPlayer.setConfirmed(null);
            SoundUtils.playSound(player, "cancel");
            SoundUtils.playSound(otherPlayer.getPlayer(), "cancel");

            getTradeGui().updateTitle();
            otherPlayer.getTradeGui().updateTitle();
            return;
        }
        if (otherPlayer.setConfirmed(null)) getTradeGui().updateTitle();
    }

    public boolean setConfirmed(Integer confirmed) {
        if (Objects.equals(this.confirmed, confirmed)) return false;
        this.confirmed = confirmed;
        getTradeGui().updateTitle();
        return true;
    }

    public void tick() {
        if (confirmed == null) return;

        confirmed -= 1;
        trade.update();
        SoundUtils.playSound(player, "countdown");
    }

    public ConcurrentHashMap<CurrencyHook, Double> getCurrencies() {
        return currencies;
    }

    public double getCurrency(String currency) {
        // by name, a reload replaces the hook instances
        for (Map.Entry<CurrencyHook, Double> entry : currencies.entrySet()) {
            if (entry.getKey().getName().equals(currency)) return entry.getValue();
        }
        return 0;
    }

    public Result setCurrency(String currency, String am) {
        synchronized (trade) {
            if (trade.isEnded()) return Result.CURRENCY_NOT_FOUND;
            return setCurrencyUnlocked(currency, am);
        }
    }

    private Result setCurrencyUnlocked(String currency, String am) {
        final Double unformatted = NumberUtils.parseNumber(am);
        if (unformatted == null && !NumberUtils.isDouble(am)) return Result.NOT_A_NUMBER;
        double amount = unformatted == null ? Double.parseDouble(am) : unformatted;
        if (Double.isNaN(amount)) return Result.NOT_A_NUMBER;
        final CurrencyHook currencyHook = HookManager.getCurrencyHook(currency);
        if (currencyHook == null) return Result.CURRENCY_NOT_FOUND;
        amount = currencyHook.usesDouble() ? amount : Math.round(amount);
        if (amount == 0) {
            currencies.keySet().removeIf(hook -> hook.getName().equals(currency));
            return Result.SUCCESS;
        }
        if (amount < 0.1) return Result.TOO_LOW_VALUE;
        if (currencyHook.getBalance(player.getUniqueId()) < amount) return Result.NOT_ENOUGH_CURRENCY;
        currencies.keySet().removeIf(hook -> hook.getName().equals(currency));
        currencies.put(currencyHook, amount);
        return Result.SUCCESS;
    }

    public int getEmptySlots() {
        int am = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null) continue;
            am++;
        }
        return am;
    }

    public enum Result {
        NOT_A_NUMBER,
        CURRENCY_NOT_FOUND,
        TOO_LOW_VALUE,
        NOT_ENOUGH_CURRENCY,
        SUCCESS
    }
}
