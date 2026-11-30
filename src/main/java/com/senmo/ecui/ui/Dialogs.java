package com.senmo.ecui.ui;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import com.senmo.ecui.Texts;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.ConfirmationDialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.server.dialog.action.CommandTemplate;
import net.minecraft.server.dialog.action.ParsedTemplate;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

/**
 * 用原版 1.21.6+ 的对话框系统做服务端 UI：
 * 不需要客户端装 mod，所有按钮都是“点击后执行一条服务端命令”。
 *
 * <p>带输入框的对话框（1.21.9+ 的 {@link Input} / {@link TextInput}）用来代替聊天栏输入：
 * 按钮上挂 {@link CommandTemplate}，玩家点下去时客户端把输入框里的内容替换进
 * {@code $(name)} 再发回来，服务端收到的仍是一条普通命令。</p>
 */
public final class Dialogs {
    private static final int BODY_WIDTH = 340;
    private static final int BUTTON_WIDTH = 200;
    private static final int INPUT_WIDTH = 220;
    /** EC 的 home 名来自 {@code StringArgumentType.word()}，这里留同样的余量。 */
    public static final int NAME_MAX_LENGTH = 32;

    private Dialogs() {}

    public static ActionButton button(Component label, Component tooltip, int width, String command) {
        Optional<Action> action = Optional.ofNullable(command)
            .map(cmd -> new StaticAction(new ClickEvent.RunCommand(cmd)));
        Optional<Component> tip = Optional.ofNullable(tooltip);
        return new ActionButton(new CommonButtonData(label, tip, width), action);
    }

    public static ActionButton button(Component label, Component tooltip, String command) {
        return button(label, tooltip, BUTTON_WIDTH, command);
    }

    /**
     * 按钮执行一条带 {@code $(变量)} 的命令模板；变量由对话框输入框填充。
     */
    public static ActionButton templateButton(Component label, Component tooltip,
                                              String commandTemplate) {
        Optional<Component> tip = Optional.ofNullable(tooltip);
        return new ActionButton(new CommonButtonData(label, tip, BUTTON_WIDTH),
            Optional.of(new CommandTemplate(template(commandTemplate))));
    }

    public static void show(ServerPlayer player, Component title, Component body,
                            List<ActionButton> buttons, int columns) {
        player.openDialog(Holder.direct(build(title, body, buttons, columns)));
    }

    /** 带输入框的对话框（例如“新建家”的名字输入）。 */
    public static void showInput(ServerPlayer player, Component title, Component body,
                                 List<Input> inputs, List<ActionButton> buttons, int columns) {
        player.openDialog(Holder.direct(
            buildWithInput(title, body, inputs, buttons, columns)));
    }

    public static MultiActionDialog buildWithInput(Component title, Component body,
                                                   List<Input> inputs, List<ActionButton> buttons,
                                                   int columns) {
        ActionButton close = button(Texts.close(), null, 100, null);
        return new MultiActionDialog(common(title, body, inputs), buttons,
            Optional.of(close), Math.max(1, columns));
    }

    public static MultiActionDialog build(Component title, Component body,
                                          List<ActionButton> buttons, int columns) {
        ActionButton close = button(Texts.close(), null, 100, null);
        return new MultiActionDialog(common(title, body, List.of()), buttons,
            Optional.of(close), Math.max(1, columns));
    }

    public static void notice(ServerPlayer player, Component title, Component body) {
        ActionButton close = button(Texts.close(), null, 100, null);
        player.openDialog(Holder.direct(new NoticeDialog(common(title, body, List.of()), close)));
    }

    /** 是 / 否确认框；{@code yesCommand} 为空时只作为提示用。 */
    public static void confirm(ServerPlayer player, Component title, Component body,
                               Component yesLabel, String yesCommand, Component noLabel) {
        ActionButton yes = button(yesLabel, null, 120, yesCommand);
        ActionButton no = button(noLabel, null, 120, null);
        player.openDialog(Holder.direct(new ConfirmationDialog(common(title, body, List.of()), yes, no)));
    }

    /** 名字输入框：key 固定为 {@code name}，命令模板里写 {@code $(name)}。 */
    public static Input nameInput(String key, Component label, String initial, int maxLength) {
        return new Input(key, new TextInput(INPUT_WIDTH, label, true,
            initial == null ? "" : initial, Math.max(1, maxLength), Optional.empty()));
    }

    private static CommonDialogData common(Component title, Component body, List<Input> inputs) {
        return new CommonDialogData(
            title,
            Optional.empty(),
            true,
            false,
            DialogAction.CLOSE,
            List.of(new PlainMessage(body, BODY_WIDTH)),
            inputs
        );
    }

    private static ParsedTemplate template(String command) {
        return parsedTemplate(command);
    }

    /** 供自检使用：把一条命令模板解析出来，验证 {@code $(name)} 能被替换。 */
    static ParsedTemplate parsedTemplate(String command) {
        return ParsedTemplate.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(command))
            .result()
            .orElseThrow(() -> new IllegalArgumentException("对话框命令模板无法解析：" + command));
    }
}
