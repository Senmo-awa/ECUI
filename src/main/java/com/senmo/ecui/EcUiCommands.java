package com.senmo.ecui;

import com.fibermc.essentialcommands.ECPerms;
import com.fibermc.essentialcommands.playerdata.PlayerData;
import com.fibermc.essentialcommands.teleportation.PlayerTeleporter;
import com.fibermc.essentialcommands.types.MinecraftLocation;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.senmo.ecui.ui.DialogBridge;
import com.senmo.ecui.ui.HomeUi;
import com.senmo.ecui.ui.NearbyUi;
import com.senmo.ecui.ui.WarpUi;
import com.senmo.ecui.ui.UiSupport;
import com.senmo.ecui.util.Tokens;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.world.level.Level;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

public final class EcUiCommands {
    private static final String HOME_NAME = "home_name";
    private static final String WARP_NAME = "warp_name";

    private EcUiCommands() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            registerNearby(dispatcher, "homesnear");
            registerNearby(dispatcher, "nearbyhomes");

            dispatcher.register(Commands.literal("ecui")
                .executes(context -> {
                    context.getSource().sendSuccess(Texts::ecuiHelp, false);
                    return 1;
                })
                .then(Commands.literal("reload")
                    .requires(EcUiCommands::isAdmin)
                    .executes(context -> {
                        EcUiConfig.reload();
                        context.getSource().sendSuccess(Texts::reloaded, false);
                        return 1;
                    }))
                .then(Commands.literal("selftest")
                    .requires(EcUiCommands::isAdmin)
                    .executes(context -> selfTest(context.getSource())))
                .then(Commands.literal("tploc")
                    .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                        .then(Commands.argument("y", DoubleArgumentType.doubleArg())
                            .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("dimension", IdentifierArgument.id())
                                    .then(Commands.argument("label", StringArgumentType.greedyString())
                                        .executes(EcUiCommands::teleportLocation)))))))
                /*
                 * 下面这些是给对话框按钮用的“无权限限制”入口。
                 *
                 * 26.x 客户端在执行点击事件里的命令前，会先按服务端下发的命令树检查一次：
                 * 如果目标节点带 requires（EC 的 /home、/warp 都带），就会弹
                 * “Confirm Command Execution / requires elevated permissions”。
                 * 把按钮统一指向 /ecui 下的无 requires 节点，权限检查仍由 EC 自己在服务端做，
                 * 但玩家不会再被那个确认框挡一次。
                 */
                .then(Commands.literal("home")
                    .executes(context -> HomeUi.open(context.getSource())))
                .then(Commands.literal("warp")
                    .executes(context -> WarpUi.open(context.getSource())))
                .then(Commands.literal("nearby")
                    .executes(context -> NearbyUi.open(context.getSource(), -1))
                    .then(Commands.argument("radius", IntegerArgumentType.integer(1, 100_000))
                        .executes(context -> NearbyUi.open(context.getSource(),
                            IntegerArgumentType.getInteger(context, "radius")))))
                .then(Commands.literal("tphome")
                    .then(Commands.argument(HOME_NAME, StringArgumentType.greedyString())
                        .executes(context -> runEc(context, HOME_NAME, "home tp "))))
                .then(Commands.literal("tpwarp")
                    .then(Commands.argument(WARP_NAME, StringArgumentType.greedyString())
                        .executes(context -> runEc(context, WARP_NAME, "warp tp "))))
                // UI 内部用：新建家（不带参数时打开名字输入框）。
                .then(Commands.literal("sethome")
                    .executes(context -> openCreate(context.getSource()))
                    .then(Commands.argument(HOME_NAME, StringArgumentType.greedyString())
                        .executes(context -> createHome(context, false))))
                .then(Commands.literal("overwritehome")
                    .then(Commands.argument(HOME_NAME, StringArgumentType.greedyString())
                        .executes(context -> createHome(context, true))))
                .then(Commands.literal("delmode")
                    .executes(context -> deleteMode(context.getSource())))
                .then(Commands.literal("delhome")
                    .then(Commands.literal("confirm")
                        .then(Commands.argument(HOME_NAME, StringArgumentType.greedyString())
                            .executes(context -> deleteHome(context, true))))
                    .then(Commands.argument(HOME_NAME, StringArgumentType.greedyString())
                        .executes(context -> deleteHome(context, false)))));
        });
    }

    private static void registerNearby(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
            .requires(EcUiCommands::isAdmin)
            .executes(context -> com.senmo.ecui.ui.NearbyUi.open(context.getSource(), -1))
            .then(Commands.argument("radius", IntegerArgumentType.integer(1, 100_000))
                .executes(context -> com.senmo.ecui.ui.NearbyUi.open(
                    context.getSource(),
                    IntegerArgumentType.getInteger(context, "radius")))));
    }

    /** /ecui sethome：没有名字参数时打开对话框里的输入框。 */
    private static int openCreate(CommandSourceStack source) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception ex) {
            source.sendFailure(Texts.playerOnly());
            return 0;
        }
        try (Lang.Scope ignored = Lang.open(player)) {
            if (!canCreate(source)) {
                source.sendFailure(Texts.noPermission());
                return 0;
            }
            if (UiSupport.choose() == UiSupport.Mode.DIALOG && DialogBridge.openHomeCreate(player)) {
                return 1;
            }
            // 没有对话框可用：退化成可点击的聊天提示，点了会把命令填进聊天栏。
            player.sendSystemMessage(Texts.createPrompt());
            return 1;
        }
    }

    /**
     * 真正创建家。走 EC 自己的 {@code /home set}、{@code /home overwritehome}，
     * 这样家数量上限、权限、反馈文案全部和 EC 一致。
     */
    private static int createHome(CommandContext<CommandSourceStack> context, boolean overwrite) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception ex) {
            source.sendFailure(Texts.playerOnly());
            return 0;
        }

        String name = StringArgumentType.getString(context, HOME_NAME);
        try (Lang.Scope ignored = Lang.open(player)) {
            if (!canCreate(source)) {
                source.sendFailure(Texts.noPermission());
                return 0;
            }
            if (!Tokens.safe(name)) {
                source.sendFailure(Texts.invalidName(name));
                return 0;
            }

            PlayerData data = PlayerData.access(player);
            boolean exists = data.existsHome(name);
            if (exists && !overwrite) {
                if (UiSupport.choose() == UiSupport.Mode.DIALOG) {
                    UiSupport.later(player, EcUiConfig.get().reopenDelayMs,
                        () -> DialogBridge.openHomeOverwrite(player, name));
                    return 1;
                }
                player.sendSystemMessage(Texts.overwritePrompt(name));
                return 1;
            }

            UiSupport.runCommand(player, (exists ? "home overwritehome " : "home set ") + name);

            // 不管成功失败都回到列表：成功时看到新家，失败时（例如家数量到上限）
            // 列表保持原样，EC 的原因也已经发到聊天栏，不会被我们盖掉。
            // 注意不能拿 PlayerData.existsHome 判断：EC 在这条命令里写的数据
            // 不会立刻反映到我们手上那份 PlayerData。
            reopenHome(player, false);
            return 1;
        }
    }

    private static int deleteMode(CommandSourceStack source) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            try (Lang.Scope ignored = Lang.open(player)) {
                if (!canDelete(source)) {
                    source.sendFailure(Texts.noPermission());
                    return 0;
                }
            }
        } catch (Exception ex) {
            source.sendFailure(Texts.playerOnly());
            return 0;
        }
        return HomeUi.open(source, true);
    }

    private static int deleteHome(CommandContext<CommandSourceStack> context, boolean confirm) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception ex) {
            source.sendFailure(Texts.playerOnly());
            return 0;
        }

        String name = StringArgumentType.getString(context, HOME_NAME);
        try (Lang.Scope ignored = Lang.open(player)) {
            if (!canDelete(source)) {
                source.sendFailure(Texts.noPermission());
                return 0;
            }
            if (!Tokens.safe(name)) {
                source.sendFailure(Texts.invalidName(name));
                return 0;
            }

            PlayerData data = PlayerData.access(player);
            if (!data.existsHome(name)) {
                source.sendFailure(Texts.homeNotFound(name));
                return 0;
            }

            if (!confirm) {
                if (UiSupport.choose() == UiSupport.Mode.DIALOG) {
                    UiSupport.later(player, EcUiConfig.get().reopenDelayMs,
                        () -> DialogBridge.openHomeDelete(player, name));
                    return 1;
                }
                player.sendSystemMessage(Texts.deletePrompt(name));
                return 1;
            }

            UiSupport.runCommand(player, "home delete " + name);
            // 留在删除模式，方便连续清理。
            reopenHome(player, true);
            return 1;
        }
    }

    /**
     * 延迟一 tick 再打开列表。
     *
     * <p>对话框按钮点击时，客户端先执行命令再关闭当前对话框；如果服务端在同一个 tick 里
     * 立刻发新对话框，客户端随后关闭旧界面的动作会把新界面一起关掉。放到下一 tick 就正常了。</p>
     */
    private static void reopenHome(ServerPlayer player, boolean deleteMode) {
        UiSupport.later(player, EcUiConfig.get().reopenDelayMs,
            () -> HomeUi.open(player.createCommandSourceStack(), deleteMode));
    }

    /** 把一条 EC 命令原样交给服务端执行（权限、冷却、延迟都由 EC 自己处理）。 */
    private static int runEc(CommandContext<CommandSourceStack> context, String nameKey, String prefix) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception ex) {
            source.sendFailure(Texts.playerOnly());
            return 0;
        }
        String name = StringArgumentType.getString(context, nameKey);
        try (Lang.Scope ignored = Lang.open(player)) {
            UiSupport.runCommand(player, prefix + name);
        }
        return 1;
    }

    private static boolean canCreate(CommandSourceStack source) {        return EcUiConfig.get().allowCreateHome && can(source, ECPerms.Registry.home_set);
    }

    private static boolean canDelete(CommandSourceStack source) {
        return EcUiConfig.get().allowDeleteHome && can(source, ECPerms.Registry.home_delete);
    }

    /**
     * EC 权限节点判定；判断失败时按“没有权限”处理，宁可少给按钮。
     *
     * <p>参数是 {@link Object}：EC 0.39 的权限节点是 {@code String}，0.42 是 {@code Identifier}，
     * 同一个源码要同时编过两个版本，所以按参数类型反射找对应的 {@code ECPerms.check}。</p>
     */
    public static boolean can(CommandSourceStack source, Object node) {
        try {
            for (var method : ECPerms.class.getMethods()) {
                if (!method.getName().equals("check") || method.getParameterCount() != 3) {
                    continue;
                }
                if (!method.getParameterTypes()[1].isInstance(node)) {
                    continue;
                }
                return (boolean) method.invoke(null, source, node, 0);
            }
            EcUiMod.LOGGER.warn("找不到适配 {} 的 ECPerms.check", node);
        } catch (Throwable throwable) {
            EcUiMod.LOGGER.warn("检查权限 {} 失败：{}", node, throwable.toString());
        }
        return false;
    }

    /**
     * 用真实的 ClientboundShowDialogPacket 编解码一次，验证动态对话框
     * （Holder.direct + StaticAction）在当前 MC 版本上能过网络层。
     */
    private static int selfTest(CommandSourceStack source) {
        if (!UiSupport.dialogAvailable()) {
            source.sendFailure(Component.literal(
                "ECUI dialog selftest skipped: this Minecraft version has no dialog API."));
            return 0;
        }
        return DialogBridge.selfTest(source) ? 1 : 0;
    }

    /**
     * /ecui tploc：管理员从“附近的家”列表点击传送时走这里。
     * 直接按扫描到的坐标传送，不依赖 Mojang 在线档案查询，离线玩家也能用。
     */
    private static int teleportLocation(CommandContext<CommandSourceStack> context)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        if (!isAdmin(source)) {
            source.sendFailure(Texts.noPermission());
            return 0;
        }
        ServerPlayer player = source.getPlayerOrException();

        Identifier dimensionId = IdentifierArgument.getId(context, "dimension");
        ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimensionId);
        if (source.getServer().getLevel(dimension) == null) {
            source.sendFailure(Component.literal("Dimension is not loaded: " + dimensionId));
            return 0;
        }

        double x = DoubleArgumentType.getDouble(context, "x");
        double y = DoubleArgumentType.getDouble(context, "y");
        double z = DoubleArgumentType.getDouble(context, "z");
        String label = StringArgumentType.getString(context, "label");

        MinecraftLocation location = new MinecraftLocation(dimension, x, y, z);
        PlayerTeleporter.requestTeleport(PlayerData.access(player), location, Component.literal(label));
        return 1;
    }

    /**
     * 管理员判定沿用 EC 的权限节点 essentialcommands.home_tp_others（默认 OP 2 级），
     * 这样 LuckPerms 里已经给管理员配好的节点可以直接复用。
     */
    public static boolean isAdmin(CommandSourceStack source) {
        if (source.permissions().hasPermission(
            new Permission.HasCommandLevel(PermissionLevel.GAMEMASTERS))) {
            return true;
        }
        try {
            return ECPerms.check(source, ECPerms.Registry.home_tp_others, 2);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
