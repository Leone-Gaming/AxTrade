package com.artillexstudios.axtrade.trade;

import com.artillexstudios.axtrade.hooks.HookManager;
import com.artillexstudios.axtrade.hooks.currency.CurrencyHook;
import com.artillexstudios.axtrade.safety.SafetyManager;
import com.artillexstudios.axtrade.utils.BlacklistUtils;
import com.artillexstudios.axtrade.utils.Cooldown;
import com.artillexstudios.axtrade.utils.NumberUtils;
import com.artillexstudios.axtrade.utils.Scheduler;
import com.artillexstudios.axtrade.utils.ShulkerUtils;
import com.artillexstudios.axtrade.utils.StringUtils;
import com.artillexstudios.axtrade.utils.TaxUtils;
import com.artillexstudios.axtrade.utils.Utils;
import dev.triumphteam.gui.guis.BaseGui;
import dev.triumphteam.gui.guis.Gui;
import dev.triumphteam.gui.guis.GuiItem;
import dev.triumphteam.gui.guis.StorageGui;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static com.artillexstudios.axtrade.AxTrade.CONFIG;
import static com.artillexstudios.axtrade.AxTrade.GUIS;
import static com.artillexstudios.axtrade.AxTrade.LANG;
import static com.artillexstudios.axtrade.AxTrade.MESSAGEUTILS;

public class TradeGui extends GuiFrame {
    private static final Cooldown<Player> confirmCooldown = new Cooldown<>();
    protected final Trade trade;
    private final TradePlayer player;
    protected final StorageGui gui;
    protected final List<Integer> slots = getSlots("own-slots");
    protected final List<Integer> otherSlots = getSlots("partner-slots");
    private String currentTitle = "";
    // copies of the own slots, what the partner's gui shows
    private volatile List<ItemStack> offerView = List.of();
    // true while the player is in the currency dialog or shulker preview, so closing the trade gui does not abort
    private boolean inInput = false;

    public TradeGui(@NotNull Trade trade, @NotNull TradePlayer player) {
        super(GUIS, player.getPlayer(), trade);
        this.trade = trade;
        this.player = player;
        this.gui = Gui.storage()
                .rows(GUIS.getInt("rows",6))
                .title(Component.empty())
                .disableItemDrop()
                .create();

        setGui(gui);
        gui.setDefaultTopClickAction(this::handleClickTop);
        gui.setDragAction(this::handleDrag);
        gui.setPlayerInventoryAction(this::handleClickBottom);
        gui.setCloseGuiAction(this::handleClose);
        // the cursor keeps its item, dropping it from a full inventory would destroy it
        gui.setOutsideClickAction(event -> event.setCancelled(true));

        if (trade.isEnded()) return;

        update();
    }

    public void update() {
        if (player.hasConfirmed()) {
            super.createItem("own.confirm-item.slot", "own.confirm-item.cancel", event -> {
                event.setCancelled(true);
                if (confirmCooldown.hasCooldown(player.getPlayer())) return;
                confirmCooldown.addCooldown(player.getPlayer(), 50L);
                player.cancel();
                trade.update();
            }, Map.of(), CONFIG.getBoolean("static-accept-item-amount", true) ? 1 : player.getConfirmed());
        } else {
            super.createItem("own.confirm-item.slot", "own.confirm-item.accept", event -> {
                event.setCancelled(true);
                if (confirmCooldown.hasCooldown(player.getPlayer())) return;
                confirmCooldown.addCooldown(player.getPlayer(), 50L);
                player.confirm();
            }, Map.of());
        }

        if (player.getOtherPlayer().hasConfirmed()) {
            super.createItem("partner.confirm-item.slot", "partner.confirm-item.cancel", event -> event.setCancelled(true), Map.of(
                    "%own-name%", player.getPlayer().getName(),
                    "%partner-name%", player.getOtherPlayer().getPlayer().getName()
            ), CONFIG.getBoolean("static-accept-item-amount", true) ? 1 : player.getOtherPlayer().getConfirmed());
        } else {
            super.createItem("partner.confirm-item.slot", "partner.confirm-item.accept", event -> event.setCancelled(true), Map.of(
                    "%own-name%", player.getPlayer().getName(),
                    "%partner-name%", player.getOtherPlayer().getPlayer().getName()
            ));
        }

        for (String currencyItem : GUIS.getSection("own").getRoutesAsStrings(false)) {
            final String currencyStr = GUIS.getString("own." + currencyItem + ".currency", null);
            if (currencyStr == null) continue;

            CurrencyHook currencyHook = HookManager.getCurrencyHook(currencyStr);
            if (currencyHook == null) continue;
            super.createItem("own." + currencyItem, event -> handleCurrencyClick(currencyStr, event), Map.of(
                    "%amount%", NumberUtils.formatNumber(player.getCurrency(currencyStr)),
                    "%tax-amount%", NumberUtils.formatNumber(TaxUtils.getTotalAfterTax(player.getCurrency(currencyStr), currencyHook)),
                    "%tax-percent%", NumberUtils.formatNumber(TaxUtils.getTaxPercent(currencyHook).doubleValue()),
                    "%tax-fee%", NumberUtils.formatNumber(TaxUtils.getTotalTax(player.getCurrency(currencyStr), currencyHook))
            ));
        }

        for (String currencyItem : GUIS.getSection("partner").getRoutesAsStrings(false)) {
            final String currencyStr = GUIS.getString("partner." + currencyItem + ".currency", null);
            if (currencyStr == null) continue;

            CurrencyHook currencyHook = HookManager.getCurrencyHook(currencyStr);
            if (currencyHook == null) continue;
            super.createItem("partner." + currencyItem, event -> event.setCancelled(true), Map.of(
                    "%amount%", NumberUtils.formatNumber(player.getOtherPlayer().getCurrency(currencyStr)),
                    "%tax-amount%", NumberUtils.formatNumber(TaxUtils.getTotalAfterTax(player.getOtherPlayer().getCurrency(currencyStr), currencyHook)),
                    "%tax-percent%", NumberUtils.formatNumber(TaxUtils.getTaxPercent(currencyHook).doubleValue()),
                    "%tax-fee%", NumberUtils.formatNumber(TaxUtils.getTotalTax(player.getOtherPlayer().getCurrency(currencyStr), currencyHook))
            ));
        }

        for (int slot : otherSlots) {
            gui.removeItem(slot);
        }

        if (!opened) return;

        List<ItemStack> otherItems = player.getOtherPlayer().getTradeGui().offerView;
        int n = 0;
        for (int slot : otherSlots) {
            if (n < otherItems.size() && otherItems.get(n) != null)
                gui.updateItem(slot, new GuiItem(otherItems.get(n), event -> event.setCancelled(true)));
            n++;
        }
    }

    private void handleClickTop(InventoryClickEvent event) {
        synchronized (trade) {
            clickTop(event);
        }
    }

    private void handleClickBottom(InventoryClickEvent event) {
        synchronized (trade) {
            clickBottom(event);
        }
    }

    private void handleDrag(InventoryDragEvent event) {
        synchronized (trade) {
            drag(event);
        }
    }

    private void clickTop(InventoryClickEvent event) {
        if (trade.isEnded()) {
            event.setCancelled(true);
            return;
        }
        if (confirmCooldown.hasCooldown(player.getPlayer())) {
            event.setCancelled(true);
            return;
        }
        ItemStack it = getItem(event);

        if (BlacklistUtils.isBlacklisted(it)) {
            event.setCancelled(true);
            MESSAGEUTILS.sendLang(player.getPlayer(), "trade.blacklisted-item");
            return;
        }

        // prevent move with number key
        if (event.getCurrentItem() == null && it != null && checkFull(event)) return;

        if (event.getCurrentItem() != null && event.getClick().isRightClick() && Tag.SHULKER_BOXES.isTagged(event.getCurrentItem().getType())) {
            handleShulkerClick(event);
            return;
        }

        if (!slots.contains(event.getSlot())) {
            event.setCancelled(true);
            ItemStack cursor = event.getCursor();
            if (cursor == null || cursor.getType().isAir()) return;
            // whatever does not fit stays on the cursor
            Map<Integer, ItemStack> left = player.getPlayer().getInventory().addItem(cursor.clone());
            cursor.setAmount(left.isEmpty() ? 0 : left.values().iterator().next().getAmount());
            return;
        }

        player.cancel();
        Scheduler.run(trade::update);
    }

    private void clickBottom(InventoryClickEvent event) {
        if (trade.isEnded()) {
            event.setCancelled(true);
            return;
        }
        ItemStack it = getItem(event);

        if (BlacklistUtils.isBlacklisted(it)) {
            event.setCancelled(true);
            MESSAGEUTILS.sendLang(player.getPlayer(), "trade.blacklisted-item");
            return;
        }

        if (event.getCurrentItem() != null) {
            if (checkFull(event)) return;

            if (event.isShiftClick() && event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY && !slots.contains(event.getView().getTopInventory().firstEmpty())) {
                event.setCancelled(true);
                for (int i : slots) {
                    if (gui.getInventory().getItem(i) == null) {
                        gui.getInventory().setItem(i, event.getCurrentItem().clone());
                        event.getCurrentItem().setAmount(0);
                        break;
                    }
                }
            }
        }

        player.cancel();
        Scheduler.run(trade::update);
    }

    private void drag(InventoryDragEvent event) {
        if (trade.isEnded()) {
            event.setCancelled(true);
            return;
        }
        boolean ownInv = true;
        for (int s : event.getRawSlots()) {
            if (s > 53) continue;
            ownInv = false;
            break;
        }

        Scheduler.run(trade::update);
        if (ownInv) return;

        if (!new HashSet<>(slots).containsAll(event.getInventorySlots())) {
            event.setCancelled(true);
            return;
        }

        player.cancel();
    }

    private void handleClose(InventoryCloseEvent event) {
        if (inInput || trade.isEnded()) return;
        trade.abort();
    }

    private boolean checkFull(Cancellable event) {
        if (!CONFIG.getBoolean("prevent-adding-items-when-inventory-full", true)) return false;

        // get items in gui
        int filledSlots = getItems(false).size();
        // get how many empty inventory slots the other player has
        int emptySlots = player.getOtherPlayer().getEmptySlots();

        if (filledSlots >= emptySlots) {
            event.setCancelled(true);
            MESSAGEUTILS.sendLang(player.getPlayer(), "trade.inventory-full");
            return true;
        }
        return false;
    }

    private void handleCurrencyClick(String currencyStr, InventoryClickEvent event) {
        event.setCancelled(true);
        if (!SafetyManager.CURRENCY_SELECTOR.get()) {
            MESSAGEUTILS.sendLang(player.getPlayer(), "safety");
            return;
        }
        player.cancel();
        trade.update();
        inInput = true;
        trade.prepTime = System.currentTimeMillis();
        event.getWhoClicked().closeInventory();

        CurrencyHook currencyHook = HookManager.getCurrencyHook(currencyStr);
        Map<String, String> replacements = Map.of("%currency%", currencyHook == null ? currencyStr : Utils.getFormattedCurrency(currencyHook));
        double current = player.getCurrency(currencyStr);
        ClickCallback.Options options = ClickCallback.Options.builder().uses(1).build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(StringUtils.format(LANG.getString("currency-editor-dialog.title", "Change %currency%"), replacements))
                        // escape would close the dialog without a callback and leave the trade stuck
                        .canCloseWithEscape(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .inputs(List.of(DialogInput.text("amount", StringUtils.format(LANG.getString("currency-editor-dialog.input", "Amount"), replacements))
                                .initial(current == 0 ? "" : NumberUtils.formatPlain(current))
                                .maxLength(32)
                                .build()))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(StringUtils.format(LANG.getString("currency-editor-dialog.confirm", "Confirm"), replacements))
                                .action(DialogAction.customClick((view, audience) -> handleCurrencyInput(currencyStr, view.getText("amount")), options))
                                .build(),
                        ActionButton.builder(StringUtils.format(LANG.getString("currency-editor-dialog.cancel", "Cancel"), replacements))
                                .action(DialogAction.customClick((view, audience) -> reopenAfterInput(), options))
                                .build()
                )));

        player.getPlayer().showDialog(dialog);
    }

    private void handleCurrencyInput(String currencyStr, @Nullable String input) {
        if (trade.isEnded()) return;
        trade.prepTime = System.currentTimeMillis();
        TradePlayer.Result addResult = player.setCurrency(currencyStr, input == null ? "" : input.trim());
        switch (addResult) {
            case SUCCESS -> MESSAGEUTILS.sendLang(player.getPlayer(), "currency-editor.success");
            case NOT_ENOUGH_CURRENCY -> MESSAGEUTILS.sendLang(player.getPlayer(), "currency-editor.not-enough");
            default -> MESSAGEUTILS.sendLang(player.getPlayer(), "currency-editor.failed");
        }
        reopenAfterInput();
    }

    private void reopenAfterInput() {
        Runnable runnable = () -> {
            if (trade.isEnded()) return;
            gui.open(player.getPlayer());
            inInput = false;
            trade.update();
            currentTitle = "";
            player.cancel();
            updateTitle();
        };
        Scheduler.run(player.getPlayer(), runnable, runnable);
    }

    public void handleShulkerClick(InventoryClickEvent event) {
        event.setCancelled(true);
        if (!SafetyManager.SHULKER_VIEWER.get()) {
            MESSAGEUTILS.sendLang(player.getPlayer(), "safety");
            return;
        }
        player.cancel();
        trade.update();
        inInput = true;
        trade.prepTime = System.currentTimeMillis();
        event.getWhoClicked().closeInventory();

        BaseGui shulkerGui = Gui.storage()
                .rows(3)
                .title(StringUtils.format(Utils.getFormattedItemName(event.getCurrentItem())))
                .disableAllInteractions()
                .create();

        shulkerGui.getInventory().setContents(ShulkerUtils.getStorageContents(event.getCurrentItem(), false).toArray(ItemStack[]::new));
        shulkerGui.setCloseGuiAction(e -> {
            Runnable runnable = () -> {
                if (trade.isEnded()) return;
                trade.prepTime = System.currentTimeMillis();
                gui.open(player.getPlayer());
                inInput = false;
                trade.update();
                currentTitle = "";
                updateTitle();
            };
            Scheduler.runLater(player.getPlayer(), runnable, runnable, 1);
        });
        shulkerGui.open(player.getPlayer());
    }

    @Nullable
    private ItemStack getItem(InventoryClickEvent event) {
        if (event.getClickedInventory() != null) {
            if (event.getClick() == ClickType.SWAP_OFFHAND && event.getClickedInventory().getType() != InventoryType.PLAYER) {
                return player.getPlayer().getInventory().getItemInOffHand();
            }
            if (event.getClick() == ClickType.NUMBER_KEY) {
                // when using a number key, the game will move it from the another inventory, so use the opposite of the clicked inventory
                Inventory inventory = event.getClickedInventory().getType() == InventoryType.PLAYER ? event.getView().getTopInventory() : event.getView().getBottomInventory();
                return inventory.getItem(event.getHotbarButton());
            }
        }
        return event.getCurrentItem();
    }

    public List<ItemStack> getItems(boolean includeAir) {
        final List<ItemStack> items = new ArrayList<>();
        for (int slot : slots) {
            ItemStack item = gui.getInventory().getItem(slot);
            if (!includeAir && (item == null || item.getType().isAir())) continue;
            items.add(item);
        }
        return items;
    }

    // must run on the viewer's thread
    void snapshotOffer() {
        List<ItemStack> items = getItems(true);
        items.replaceAll(item -> item == null ? null : item.clone());
        offerView = items;
    }

    // removes the offered items from the gui and returns them
    List<ItemStack> takeItems() {
        List<ItemStack> items = new ArrayList<>();
        for (int slot : slots) {
            ItemStack item = gui.getInventory().getItem(slot);
            if (item == null || item.getType().isAir()) continue;
            items.add(item.clone());
            gui.getInventory().setItem(slot, null);
        }
        return items;
    }

    public void updateTitle() {
        String newTitle = GUIS.getString("title")
                .replace("%player%", player.getOtherPlayer().getPlayer().getName())
                .replace("%own-status%", player.hasConfirmed() ? LANG.getString("placeholders.ready") : LANG.getString("placeholders.waiting"))
                .replace("%partner-status%", player.getOtherPlayer().hasConfirmed() ? LANG.getString("placeholders.ready") : LANG.getString("placeholders.waiting"));

        // don't update title if it didn't change
        if (currentTitle.equals(newTitle)) return;
        this.currentTitle = newTitle;

        Runnable runnable = () -> {
            Inventory topInv = player.getPlayer().getOpenInventory().getTopInventory();
            if (topInv.equals(gui.getInventory())) {
                TitleUpdater.setTitle(player.getPlayer(), StringUtils.format(newTitle));
            }
        };

        Scheduler.runLater(player.getPlayer(), runnable, runnable, 1);
    }

    public void open() {
        Runnable runnable = () -> {
            if (trade.isEnded()) return;
            gui.open(player.getPlayer());
            updateTitle();
            opened = true;
        };
        Scheduler.run(player.getPlayer(), runnable, runnable);
    }
}
