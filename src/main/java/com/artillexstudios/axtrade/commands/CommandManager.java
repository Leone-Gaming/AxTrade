package com.artillexstudios.axtrade.commands;

import com.artillexstudios.axtrade.AxTrade;
import com.artillexstudios.axtrade.commands.subcommands.Accept;
import com.artillexstudios.axtrade.commands.subcommands.Deny;
import com.artillexstudios.axtrade.commands.subcommands.Force;
import com.artillexstudios.axtrade.commands.subcommands.Logs;
import com.artillexstudios.axtrade.commands.subcommands.Preview;
import com.artillexstudios.axtrade.commands.subcommands.Reload;
import com.artillexstudios.axtrade.commands.subcommands.Request;
import com.artillexstudios.axtrade.commands.subcommands.Toggle;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static com.artillexstudios.axtrade.AxTrade.CONFIG;
import static com.artillexstudios.axtrade.AxTrade.MESSAGEUTILS;

/**
 * Registers the trade command through Paper's Brigadier API. Aliases are read once, on startup.
 */
public class CommandManager {
    private static final String PLAYER = "player";

    public static void load() {
        List<String> aliases = CONFIG.getStringList("command-aliases");
        if (aliases.isEmpty()) return;

        AxTrade.getInstance().getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(build(aliases.getFirst()), "Trade with other players", aliases.subList(1, aliases.size())));
    }

    private static LiteralCommandNode<CommandSourceStack> build(String name) {
        return Commands.literal(name)
                .requires(source -> source.getSender().hasPermission("axtrade.trade"))
                .executes(ctx -> asPlayer(ctx, player -> Request.INSTANCE.execute(player, null)))
                .then(playerArgument().executes(ctx -> withTarget(ctx, Request.INSTANCE::execute)))
                .then(Commands.literal("accept")
                        .then(playerArgument().executes(ctx -> withTarget(ctx, Accept.INSTANCE::execute))))
                .then(Commands.literal("deny")
                        .then(playerArgument().executes(ctx -> withTarget(ctx, Deny.INSTANCE::execute))))
                .then(Commands.literal("toggle")
                        .requires(source -> source.getSender().hasPermission("axtrade.toggle"))
                        .executes(ctx -> {
                            Toggle.INSTANCE.execute(ctx.getSource().getSender(), null);
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(playerArgument()
                                .requires(source -> source.getSender().hasPermission("axtrade.toggle.other"))
                                .executes(ctx -> {
                                    Player target = resolvePlayer(ctx);
                                    if (target != null) Toggle.INSTANCE.execute(ctx.getSource().getSender(), target);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("reload")
                        .requires(source -> source.getSender().hasPermission("axtrade.admin"))
                        .executes(ctx -> {
                            Reload.INSTANCE.execute(ctx.getSource().getSender());
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("force")
                        .requires(source -> source.getSender().hasPermission("axtrade.admin"))
                        .then(playerArgument().executes(ctx -> withTarget(ctx, Force.INSTANCE::execute))))
                .then(Commands.literal("preview")
                        .requires(source -> source.getSender().hasPermission("axtrade.admin"))
                        .executes(ctx -> asPlayer(ctx, Preview.INSTANCE::execute)))
                .then(Commands.literal("logs")
                        .requires(source -> source.getSender().hasPermission("axtrade.admin"))
                        .then(playerArgument()
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(ctx -> asPlayer(ctx, player -> Logs.INSTANCE.execute(player,
                                                StringArgumentType.getString(ctx, PLAYER), IntegerArgumentType.getInteger(ctx, "page")))))))
                .build();
    }

    // a plain word instead of a selector argument, so unknown names get the lang message instead of a vanilla error
    private static RequiredArgumentBuilder<CommandSourceStack, String> playerArgument() {
        return Commands.argument(PLAYER, StringArgumentType.word())
                .suggests((ctx, builder) -> {
                    String remaining = builder.getRemainingLowerCase();
                    CommandSender sender = ctx.getSource().getSender();
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        if (sender instanceof Player self && !self.canSee(online)) continue;
                        if (online.getName().toLowerCase().startsWith(remaining)) builder.suggest(online.getName());
                    }
                    return builder.buildFuture();
                });
    }

    private static int asPlayer(CommandContext<CommandSourceStack> ctx, Consumer<Player> action) {
        if (ctx.getSource().getSender() instanceof Player player) {
            action.accept(player);
        } else {
            MESSAGEUTILS.sendLang(ctx.getSource().getSender(), "commands.player-only");
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int withTarget(CommandContext<CommandSourceStack> ctx, BiConsumer<Player, Player> action) {
        return asPlayer(ctx, player -> {
            Player target = resolvePlayer(ctx);
            if (target != null) action.accept(player, target);
        });
    }

    @Nullable
    private static Player resolvePlayer(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, PLAYER);
        Player target = Bukkit.getPlayerExact(name);
        CommandSender sender = ctx.getSource().getSender();
        if (target == null || (sender instanceof Player self && !self.canSee(target))) {
            MESSAGEUTILS.sendLang(sender, "commands.invalid-player", Map.of("%player%", name));
            return null;
        }
        return target;
    }
}
