package com.artillexstudios.axtrade.trade;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks the window each player has open so its title can be resent with the same container id and type.
 * Only loaded when PacketEvents is installed.
 */
final class PacketTitleUpdater extends PacketListenerAbstract {
    private record OpenWindow(int containerId, int type) {
    }

    private final Map<UUID, OpenWindow> openWindows = new ConcurrentHashMap<>();

    PacketTitleUpdater() {
        super(PacketListenerPriority.MONITOR);
        PacketEvents.getAPI().getEventManager().registerListener(this);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled() || event.getUser().getUUID() == null) return;
        if (event.getPacketType() == PacketType.Play.Server.OPEN_WINDOW) {
            WrapperPlayServerOpenWindow packet = new WrapperPlayServerOpenWindow(event);
            openWindows.put(event.getUser().getUUID(), new OpenWindow(packet.getContainerId(), packet.getType()));
        } else if (event.getPacketType() == PacketType.Play.Server.CLOSE_WINDOW) {
            openWindows.remove(event.getUser().getUUID());
        }
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.CLOSE_WINDOW && event.getUser().getUUID() != null) {
            openWindows.remove(event.getUser().getUUID());
        }
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        if (event.getUser().getUUID() != null) openWindows.remove(event.getUser().getUUID());
    }

    /**
     * @return false if the open window is unknown, so the caller can fall back to Bukkit
     */
    boolean setTitle(Player player, Component title) {
        OpenWindow window = openWindows.get(player.getUniqueId());
        if (window == null) return false;

        PacketEvents.getAPI().getPlayerManager().sendPacket(player, new WrapperPlayServerOpenWindow(window.containerId(), window.type(), title));
        // reopening the screen clears it client side, so resend the contents
        player.updateInventory();
        return true;
    }
}
