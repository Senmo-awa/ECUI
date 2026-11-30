package com.senmo.ecui.ui;

import io.netty.buffer.Unpooled;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;

import java.util.List;
import java.util.Map;

/**
 * 用真实的 {@link ClientboundShowDialogPacket} 编解码一次，验证动态对话框在当前 MC 版本上
 * 能过网络层。只有对话框 API 存在时才会加载。
 *
 * <p>同时验证两种新对话框：带文本输入框的“新建家”，以及命令模板里的 {@code $(name)}
 * 替换——这两处只要有一个不兼容，玩家点“创建”就会静默失败，所以在自检里先跑一遍。</p>
 */
final class DialogSelfTest {
    private DialogSelfTest() {}

    static boolean run(CommandSourceStack source) {
        boolean ok = true;
        StringBuilder report = new StringBuilder("ECUI dialog codec: ");

        MultiActionDialog plain = Dialogs.build(
            Component.literal("ECUI selftest"),
            Component.literal("dialog codec"),
            List.of(Dialogs.button(Component.literal("Test"), Component.literal("tooltip"), "/say hi")),
            1
        );
        ok &= check(source, plain, report, "plain");

        List<Input> inputs = List.of(Dialogs.nameInput("name", Component.literal("name"), "home", 32));
        MultiActionDialog withInput = Dialogs.buildWithInput(
            Component.literal("ECUI selftest input"),
            Component.literal("input codec"),
            inputs,
            List.of(Dialogs.templateButton(Component.literal("Create"), null, "/ecui sethome $(name)")),
            1
        );
        ok &= check(source, withInput, report, "input");

        String instantiated = instantiateTemplate();
        boolean templateUrlOk = "/ecui sethome home".equals(instantiated);
        report.append("template=").append(templateUrlOk ? "OK" : instantiated).append(' ');
        ok &= templateUrlOk;

        source.sendSuccess(() -> Component.literal(report.toString().trim()), false);
        return ok;
    }

    private static boolean check(CommandSourceStack source, Dialog dialog,
                                 StringBuilder report, String label) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(), source.getServer().registryAccess());
        try {
            ClientboundShowDialogPacket packet = new ClientboundShowDialogPacket(Holder.direct(dialog));
            ClientboundShowDialogPacket.STREAM_CODEC.encode(buffer, packet);
            ClientboundShowDialogPacket decoded = ClientboundShowDialogPacket.STREAM_CODEC.decode(buffer);
            String name = decoded.dialog().value().getClass().getSimpleName();
            int trailing = buffer.readableBytes();
            report.append(label).append('=').append(name).append(",trailing=").append(trailing).append(' ');
            return trailing == 0;
        } catch (Throwable throwable) {
            report.append(label).append("=FAILED(").append(throwable).append(") ");
            return false;
        } finally {
            buffer.release();
        }
    }

    private static String instantiateTemplate() {
        try {
            var template = Dialogs.parsedTemplate("/ecui sethome $(name)");
            return template.instantiate(Map.of("name", "home"));
        } catch (Throwable throwable) {
            return "FAILED(" + throwable + ")";
        }
    }
}
