package com.artillexstudios.axtrade.trade;

import com.artillexstudios.axtrade.request.Requests;
import com.artillexstudios.axtrade.utils.Scheduler;

import java.util.Map;

import static com.artillexstudios.axtrade.AxTrade.CONFIG;
import static com.artillexstudios.axtrade.AxTrade.MESSAGEUTILS;

public class TradeTicker {

    public static void start() {
        Scheduler.runTimer(() -> {
            for (Trade trade : Trades.getTrades()) {
                trade.tick();
            }

            Requests.getRequests().removeIf(request -> {
                if (System.currentTimeMillis() - request.getTime() <= CONFIG.getInt("trade-request-expire-seconds", 60) * 1_000L) return false;
                if (request.isActive()) {
                    MESSAGEUTILS.sendLang(request.getSender(), "request.expired", Map.of("%player%", request.getReceiver().getName()));
                }
                return true;
            });
        }, 20, 20);
    }
}
