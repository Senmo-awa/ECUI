package com.senmo.ecui.ui;

import com.senmo.ecui.EcUiConfig;
import com.senmo.ecui.EcUiMod;
import com.senmo.ecui.Texts;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 选择当前服务器可用的 UI 后端。
 *
 * <p>1.21.6+ / 26.x 有原版服务端对话框；更早的版本没有。所有直接引用对话框类的代码都放在
 * {@link DialogBridge} 后面，只有确认对话框 API 存在时才加载，这样同一份源码在“只有物品栏”
 * 的版本上也能启动。</p>
 */
public final class UiSupport {
    private UiSupport() {}

    public enum Mode {
        DIALOG,
        INVENTORY,
        NONE
    }

    private static volatile Boolean dialogAvailable;

    public static boolean dialogAvailable() {
        Boolean cached = dialogAvailable;
        if (cached != null) {
            return cached;
        }
        boolean available;
        try {
            Class.forName("net.minecraft.server.dialog.MultiActionDialog", false,
                UiSupport.class.getClassLoader());
            available = true;
        } catch (Throwable ignored) {
            available = false;
        }
        dialogAvailable = available;
        return available;
    }

    public static Mode choose() {
        EcUiConfig config = EcUiConfig.get();
        if (config.wantsInventory()) {
            return Mode.INVENTORY;
        }
        if (dialogAvailable()) {
            return Mode.DIALOG;
        }
        if (config.wantsDialog() && !config.fallbackToInventory) {
            return Mode.NONE;
        }
        return Mode.INVENTORY;
    }

    public static void notice(ServerPlayer player, Component title, Component body) {
        if (choose() == Mode.DIALOG && DialogBridge.notice(player, title, body)) {
            return;
        }
        player.sendSystemMessage(title);
        player.sendSystemMessage(body);
    }

    public static void logFallback(String what, Throwable throwable) {
        EcUiMod.LOGGER.warn("{} 的自定义屏幕不可用，尝试物品栏 UI：{}", what, throwable.toString());
    }

    /**
     * 延迟一小会儿再执行，然后回到服务端线程。
     *
     * <p>对话框按钮的执行顺序是「服务端执行命令 → 客户端关闭当前界面」。如果服务端在命令里
     * 立刻 {@code openDialog}，新界面会先到、随后被客户端的关闭动作覆盖，表现为“点了没反应”。
     * 隔一小段时间再打开就正常了。</p>
     */
    public static void later(ServerPlayer player, int delayMs, Runnable action) {
        var server = player.level().getServer();
        java.util.concurrent.CompletableFuture.delayedExecutor(delayMs,
                java.util.concurrent.TimeUnit.MILLISECONDS)
            .execute(() -> server.execute(() -> {
                if (player.isRemoved() || player.hasDisconnected()) {
                    return;
                }
                try {
                    action.run();
                } catch (Throwable throwable) {
                    EcUiMod.LOGGER.warn("延迟执行 UI 动作失败：{}", throwable.toString());
                }
            }));
    }

    /** @return 命令返回值（≥1 表示成功，0 表示失败或没有执行）。 */
    public static int runCommand(ServerPlayer player, String command) {
        if (command == null || command.isBlank()) {
            return 0;
        }
        String normalized = command.startsWith("/") ? command.substring(1) : command;
        var source = player.createCommandSourceStack();
        try {
            var dispatcher = player.level().getServer().getCommands().getDispatcher();
            return dispatcher.execute(dispatcher.parse(normalized, source));
        } catch (CommandSyntaxException ex) {
            source.sendFailure(Component.literal(ex.getMessage()));
            return 0;
        } catch (Throwable throwable) {
            EcUiMod.LOGGER.warn("执行 UI 命令失败：/{}", normalized, throwable);
            player.sendSystemMessage(Texts.commandFailed());
            return 0;
        }
    }
}
