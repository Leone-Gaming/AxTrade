package com.artillexstudios.axtrade.utils;

import com.artillexstudios.axtrade.AxTrade;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Paper's region-aware schedulers, which also work on Folia. Delays are in ticks.
 */
public final class Scheduler {

    private Scheduler() {
    }

    public static void run(Runnable runnable) {
        Bukkit.getGlobalRegionScheduler().run(AxTrade.getInstance(), task -> runnable.run());
    }

    public static void runLater(Runnable runnable, long delay) {
        Bukkit.getGlobalRegionScheduler().runDelayed(AxTrade.getInstance(), task -> runnable.run(), Math.max(1, delay));
    }

    public static void runTimer(Runnable runnable, long delay, long period) {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(AxTrade.getInstance(), task -> runnable.run(), Math.max(1, delay), period);
    }

    public static void runAt(Location location, Runnable runnable) {
        Bukkit.getRegionScheduler().run(AxTrade.getInstance(), location, task -> runnable.run());
    }

    public static void runLaterAt(Location location, Runnable runnable, long delay) {
        Bukkit.getRegionScheduler().runDelayed(AxTrade.getInstance(), location, task -> runnable.run(), Math.max(1, delay));
    }

    /**
     * Runs on the entity's thread; {@code retired} runs instead if the entity was removed first.
     *
     * @return false if the entity is already gone, then neither of them runs
     */
    public static boolean run(Entity entity, Runnable runnable, Runnable retired) {
        return entity.getScheduler().run(AxTrade.getInstance(), task -> runnable.run(), retired) != null;
    }

    public static void runLater(Entity entity, Runnable runnable, Runnable retired, long delay) {
        entity.getScheduler().runDelayed(AxTrade.getInstance(), task -> runnable.run(), retired, Math.max(1, delay));
    }

    public static void runLaterAsync(Runnable runnable, long delay) {
        Bukkit.getAsyncScheduler().runDelayed(AxTrade.getInstance(), task -> runnable.run(), delay * 50, TimeUnit.MILLISECONDS);
    }

    public static void runAsyncTimer(Consumer<ScheduledTask> task, long delay, long period) {
        Bukkit.getAsyncScheduler().runAtFixedRate(AxTrade.getInstance(), task, Math.max(1, delay * 50), period * 50, TimeUnit.MILLISECONDS);
    }
}
