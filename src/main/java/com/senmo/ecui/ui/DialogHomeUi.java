package com.senmo.ecui.ui;

import com.senmo.ecui.Texts;
import com.senmo.ecui.util.Tokens;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * 原版服务端对话框版本的家列表。只在确认 {@code MultiActionDialog} 存在后由
 * {@link DialogBridge} 加载。
 */
final class DialogHomeUi {
    private DialogHomeUi() {}

    static void open(ServerPlayer player, int total, List<HomeUi.HomeItem> homes,
                     boolean truncated, boolean admin, boolean deleteMode,
                     boolean canCreate, boolean canDelete) {
        List<ActionButton> buttons = new ArrayList<>(homes.size() + 3);
        for (HomeUi.HomeItem home : homes) {
            if (deleteMode) {
                buttons.add(Dialogs.button(
                    Texts.homeButtonDeleting(home.name()),
                    deleteTooltip(home),
                    Tokens.safe(home.name()) ? "/ecui delhome " + home.name() : null));
                continue;
            }
            Component tooltip = Texts.locationTooltip(home.location(), home.distance());
            String command = null;
            if (home.safe()) {
                command = home.command();
                tooltip = Texts.safeTeleportHint(tooltip);
            } else {
                tooltip = Texts.unsafeNameTooltip(tooltip);
            }
            buttons.add(Dialogs.button(Texts.homeButton(home.name()), tooltip, command));
        }

        if (admin && !deleteMode) {
            buttons.add(Dialogs.button(
                Texts.nearbyButtonAdmin(),
                Texts.nearbyButtonAdminTooltip(),
                "/ecui nearby"
            ));
        }

        if (canCreate && !deleteMode) {
            buttons.add(Dialogs.button(Texts.createHome(), Texts.createHomeTooltip(), "/ecui sethome"));
        }

        if (canDelete) {
            if (deleteMode) {
                buttons.add(Dialogs.button(Texts.deleteModeOn(), Texts.deleteModeOnTooltip(), "/ecui home"));
            } else {
                buttons.add(Dialogs.button(Texts.deleteMode(), Texts.deleteModeTooltip(), "/ecui delmode"));
            }
        }

        buttons.add(Dialogs.button(Texts.switchToWarps(), Texts.switchTooltip(), "/ecui warp"));

        Component body;
        if (deleteMode) {
            body = Component.empty()
                .append(Texts.deleteModeBody())
                .append(Component.literal("\n"))
                .append(homes.isEmpty() ? Texts.deleteModeEmpty() : Texts.deleteModeHint());
        } else {
            body = homes.isEmpty() ? Texts.homeEmptyButCreatable() : Texts.homeBody(truncated);
        }
        Dialogs.show(player, Texts.homeTitle(total), body, buttons, 2);
    }

    private static Component deleteTooltip(HomeUi.HomeItem home) {
        Component base = Texts.locationTooltip(home.location(), home.distance());
        if (!Tokens.safe(home.name())) {
            return Texts.unsafeNameTooltip(base);
        }
        return Component.empty().append(base).append(Component.literal("\n"))
            .append(Texts.deleteModeHint());
    }

    /** 新建家：输入名字，创建在当前位置。 */
    static void openCreate(ServerPlayer player) {
        List<Input> inputs = List.of(
            Dialogs.nameInput("name", Texts.createNameLabel(), "home", Dialogs.NAME_MAX_LENGTH));
        ActionButton create = Dialogs.templateButton(
            Texts.createConfirm(), null, "/ecui sethome $(name)");
        Dialogs.showInput(player, Texts.createTitle(), Texts.createBody(), inputs, List.of(create), 1);
    }

    static void openOverwriteConfirm(ServerPlayer player, String name) {
        Dialogs.confirm(player, Texts.overwriteTitle(), Texts.overwriteBody(name),
            Texts.overwriteYes(), "/ecui overwritehome " + name, Texts.cancel());
    }

    static void openDeleteConfirm(ServerPlayer player, String name) {
        Dialogs.confirm(player, Texts.deleteTitle(), Texts.deleteBody(name),
            Texts.deleteYes(), "/ecui delhome confirm " + name, Texts.cancel());
    }
}
