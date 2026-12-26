package com.artillexstudios.axtrade.trade.logging.type;

import com.artillexstudios.axtrade.trade.logging.ItemType;
import com.artillexstudios.axtrade.trade.logging.TradeItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.inventory.ItemStack;

import java.util.Base64;

public class ItemStackTradeItem implements TradeItem {

    private final ItemStack stack;

    public ItemStackTradeItem(ItemStack stack) {
        this.stack = stack;
    }

    @Override
    public Component display() {
        return Component.text(stack.getAmount() + "x ")
                .color(NamedTextColor.WHITE)
                .append(
                        stack.displayName()
                                .hoverEvent(stack)
                );
    }

    @Override
    public ItemType itemType() {
        return ItemType.ITEM;
    }

    @Override
    public double amount() {
        return stack.getAmount();
    }

    @Override
    public String serialize() {
        return Base64.getEncoder().encodeToString(stack.serializeAsBytes());
    }
}
