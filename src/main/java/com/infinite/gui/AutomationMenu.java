package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.config.GameContent;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Requirement;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class AutomationMenu extends Menu {
    public AutomationMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#4FD8FF><bold>Automation"; }
    @Override protected int rows() { return 5; }

    @Override
    protected void draw() {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        int[] slots = {19, 20, 21, 22, 23, 24, 25};
        int i = 0;
        set(4, ItemBuilder.of("OBSERVER").name(Fmt.ACCENT + "<bold>Automation").lore(
                Fmt.LABEL + "Left-click a feature to toggle it.", Fmt.LABEL + "Right-click to cycle its setting.",
                Fmt.kv("Speed bonus", NumberFormatter.percent(s.stats().additive("automation.speed")))).build());
        for (GameContent.AutomationDef def : e.content().automation.values()) {
            if (i >= slots.length) break;
            boolean unlocked = e.automationUnlocked(s, def.id());
            boolean enabled = plugin.automation().enabled(s, def.id());
            List<String> lore = new ArrayList<>();
            for (String l : def.description()) lore.add(Fmt.LABEL + l);
            lore.add(Fmt.LINE);
            if (!unlocked) {
                lore.add(Fmt.BAD + "Locked — unlock with any of:");
                for (Requirement r : def.unlockAny()) lore.add(Fmt.LABEL + "• " + String.join(" & ", r.describe()).replace("Flag:unlock.", "Unlock: "));
            } else {
                lore.add(Fmt.kv("Status", enabled ? Fmt.GOOD + "ENABLED" : Fmt.BAD + "DISABLED"));
                String setting = plugin.automation().settingDescription(s, def.id());
                if (setting != null) lore.add(Fmt.kv("Setting", setting));
                lore.add("");
                lore.add(Fmt.GOOD + "▶ Click to toggle" + (setting != null ? Fmt.DIM + " | Right-click: change setting" : ""));
            }
            set(slots[i++], ItemBuilder.of(unlocked ? def.icon() : "GRAY_DYE").name(def.name()).lore(lore).glow(unlocked && enabled).build(), c -> {
                if (!unlocked) { plugin.actions().error(player, "automation-locked"); return; }
                if (c.isRightClick()) plugin.automation().cycleSetting(s, def.id());
                else plugin.actions().toggleAutomation(player, def.id());
                redraw();
            });
        }
        back(40, () -> new MainMenu(plugin, player).open());
    }
}
