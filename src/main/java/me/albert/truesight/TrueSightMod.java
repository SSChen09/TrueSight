package me.albert.truesight;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import java.util.Locale;
import java.util.Set;

/**
 * 客户端入口:注册 /truesight 命令用于手动开启/关闭或调整参数,断线自动关闭。
 * 用法:/truesight [半径] [每批包数] [休息时间ms],再敲一次关闭;
 * /truesight ore set|add|remove|list|reset 单/多选目标矿物(Tab 可补全);
 * /truesight height [Y|reset] 设置触发高度,只对 Y 低于该值的矿物触发;
 * /truesight mine on|off 开关 Baritone 联动(运行 #mine 时把真视已揭示矿物交给该任务)。
 */
public class TrueSightMod implements ClientModInitializer {

    private static final SuggestionProvider<FabricClientCommandSource> ALL_ORE_SUGGESTIONS = (ctx, builder) -> {
        String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String name : TrueSight.getSelectableOreNames()) {
            if (name.startsWith(remaining)) builder.suggest(name);
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<FabricClientCommandSource> ADD_ORE_SUGGESTIONS = (ctx, builder) -> {
        String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
        Set<String> selected = TrueSight.getSelectedOreNames();
        for (String name : TrueSight.getSelectableOreNames()) {
            if (!selected.contains(name) && name.startsWith(remaining)) builder.suggest(name);
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<FabricClientCommandSource> REMOVE_ORE_SUGGESTIONS = (ctx, builder) -> {
        String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
        Set<String> selected = TrueSight.getSelectedOreNames();
        for (String name : TrueSight.getSelectableOreNames()) {
            if (selected.contains(name) && name.startsWith(remaining)) builder.suggest(name);
        }
        return builder.buildFuture();
    };

    private static final SuggestionProvider<FabricClientCommandSource> HEIGHT_SUGGESTIONS = (ctx, builder) -> {
        String remaining = builder.getRemaining();
        for (String value : new String[]{"-64", "-32", "-16", "0", "16", "64", "120"}) {
            if (value.startsWith(remaining)) builder.suggest(value);
        }
        return builder.buildFuture();
    };

    @Override
    public void onInitializeClient() {
        TrueSight.init();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("truesight")
                        .executes(ctx -> {
                            TrueSight.toggle();
                            return 1;
                        })
                        .then(ClientCommands.literal("ore")
                                .executes(ctx -> {
                                    TrueSight.listTargetOres();
                                    return 1;
                                })
                                .then(ClientCommands.literal("list").executes(ctx -> {
                                    TrueSight.listTargetOres();
                                    return 1;
                                }))
                                .then(ClientCommands.literal("reset").executes(ctx -> {
                                    TrueSight.resetTargetOres();
                                    return 1;
                                }))
                                .then(ClientCommands.literal("set")
                                        .then(ClientCommands.argument("ore", StringArgumentType.word())
                                                .suggests(ALL_ORE_SUGGESTIONS)
                                                .executes(ctx -> TrueSight.selectOre(StringArgumentType.getString(ctx, "ore")) ? 1 : 0)))
                                .then(ClientCommands.literal("add")
                                        .then(ClientCommands.argument("ore", StringArgumentType.word())
                                                .suggests(ADD_ORE_SUGGESTIONS)
                                                .executes(ctx -> TrueSight.addTargetOre(StringArgumentType.getString(ctx, "ore")) ? 1 : 0)))
                                .then(ClientCommands.literal("remove")
                                        .then(ClientCommands.argument("ore", StringArgumentType.word())
                                                .suggests(REMOVE_ORE_SUGGESTIONS)
                                                .executes(ctx -> TrueSight.removeTargetOre(StringArgumentType.getString(ctx, "ore")) ? 1 : 0))))
                        .then(ClientCommands.literal("height")
                                .executes(ctx -> {
                                    TrueSight.listTriggerHeight();
                                    return 1;
                                })
                                .then(ClientCommands.literal("reset").executes(ctx -> {
                                    TrueSight.resetTriggerHeight();
                                    return 1;
                                }))
                                .then(ClientCommands.argument("y", IntegerArgumentType.integer(-1024, 1024))
                                        .suggests(HEIGHT_SUGGESTIONS)
                                        .executes(ctx -> {
                                            TrueSight.setTriggerHeight(IntegerArgumentType.getInteger(ctx, "y"));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("mine")
                                .executes(ctx -> {
                                    TrueSight.listAutoMine();
                                    return 1;
                                })
                                .then(ClientCommands.literal("on").executes(ctx -> {
                                    TrueSight.setAutoMine(true);
                                    return 1;
                                }))
                                .then(ClientCommands.literal("off").executes(ctx -> {
                                    TrueSight.setAutoMine(false);
                                    return 1;
                                })))
                        .then(ClientCommands.argument("radius", IntegerArgumentType.integer(1, 64))
                                .executes(ctx -> run(ctx, TrueSight.getBatchSize(), TrueSight.getBatchSleepMs()))
                                .then(ClientCommands.argument("batch", IntegerArgumentType.integer(1))
                                        .executes(ctx -> run(ctx, IntegerArgumentType.getInteger(ctx, "batch"), TrueSight.getBatchSleepMs()))
                                        .then(ClientCommands.argument("sleepMs", LongArgumentType.longArg(1))
                                                .executes(ctx -> run(ctx, IntegerArgumentType.getInteger(ctx, "batch"),
                                                        LongArgumentType.getLong(ctx, "sleepMs"))))))));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> TrueSight.stop());
    }

    private static int run(CommandContext<FabricClientCommandSource> ctx, int batchSize, long batchSleepMs) {
        TrueSight.configure(IntegerArgumentType.getInteger(ctx, "radius"), batchSize, batchSleepMs);
        TrueSight.toggle();
        return 1;
    }
}
