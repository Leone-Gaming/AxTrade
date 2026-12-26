package com.artillexstudios.axtrade.listeners;

import com.artillexstudios.axtrade.request.Requests;
import com.artillexstudios.axtrade.trade.Trade;
import com.artillexstudios.axtrade.trade.Trades;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

import static com.artillexstudios.axtrade.AxTrade.CONFIG;
import static com.artillexstudios.axtrade.AxTrade.MESSAGEUTILS;

public class TradeListeners implements Listener {

    // early, so the returned items are in the inventory when other plugins save it
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(@NotNull PlayerQuitEvent event) {
        handleQuitTrade(event);
        handleQuitRequest(event);
    }

    public void handleQuitTrade(@NotNull PlayerQuitEvent event) {
        Player player = event.getPlayer();
        for (Trade trade : Trades.getTrades()) {
            if (involves(trade, player)) trade.leave(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(@NotNull PlayerDeathEvent event) {
        for (Trade trade : Trades.getTrades()) {
            if (involves(trade, event.getEntity())) trade.death(event);
        }
    }

    public void handleQuitRequest(@NotNull PlayerQuitEvent event) {
        Requests.getRequests().removeIf(request -> {
            if (request.getSender().equals(event.getPlayer())) return true;
            if (!request.getReceiver().equals(event.getPlayer())) return false;
            if (request.isActive()) {
                MESSAGEUTILS.sendLang(request.getSender(), "request.expired", Map.of("%player%", request.getReceiver().getName()));
            }
            return true;
        });
    }

    @EventHandler
    public void onDrop(@NotNull PlayerDropItemEvent event) {
        Trade trade = Trades.getTrade(event.getPlayer());
        if (trade == null || trade.isEnded()) return;
        // cancelling puts the item back, and destroys it if there is no room
        if (!hasRoomFor(event.getPlayer(), event.getItemDrop().getItemStack())) return;
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(@NotNull EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        cancelIfTrading(player, event);
    }

    @EventHandler
    public void onArrowPickup(@NotNull PlayerPickupArrowEvent event) {
        cancelIfTrading(event.getPlayer(), event);
    }

    @EventHandler
    public void onMove(@NotNull PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        Trade trade = Trades.getTrade(event.getPlayer());
        if (trade == null) return;
        if (!CONFIG.getBoolean("abort.move", true)) return;
        if (System.currentTimeMillis() - trade.getPrepTime() < 1_000L) return;
        if (event.getFrom().distanceSquared(event.getTo()) == 0) return;
        trade.abort();
    }

    @EventHandler
    public void onInteract(@NotNull PlayerInteractEvent event) {
        Trade trade = Trades.getTrade(event.getPlayer());
        if (trade == null || trade.isEnded()) return;
        if (!CONFIG.getBoolean("abort.interact", true)) return;
        if (System.currentTimeMillis() - trade.getPrepTime() < 1_000L) return;
        event.setCancelled(true);
        trade.abort();
    }

    @EventHandler
    public void onCommand(@NotNull PlayerCommandPreprocessEvent event) {
        Trade trade = Trades.getTrade(event.getPlayer());
        if (trade == null || trade.isEnded()) return;
        if (!CONFIG.getBoolean("abort.command", true)) return;
        event.setCancelled(true);
        trade.abort();
    }

    private void cancelIfTrading(Player player, Cancellable event) {
        Trade trade = Trades.getTrade(player);
        if (trade == null) return;
        event.setCancelled(true);
    }

    private boolean involves(Trade trade, Player player) {
        return trade.getPlayer1().getPlayer().equals(player) || trade.getPlayer2().getPlayer().equals(player);
    }

    private boolean hasRoomFor(Player player, ItemStack item) {
        int room = 0;
        for (ItemStack content : player.getInventory().getStorageContents()) {
            if (content == null) room += item.getMaxStackSize();
            else if (content.isSimilar(item)) room += Math.max(0, content.getMaxStackSize() - content.getAmount());
        }
        return room >= item.getAmount();
    }
}
