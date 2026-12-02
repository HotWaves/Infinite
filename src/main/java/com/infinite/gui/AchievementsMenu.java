package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.engine.PlayerSession;
import com.infinite.model.AchievementDef;
import com.infinite.model.Effect;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class AchievementsMenu extends PagedMenu<AchievementDef> {
    public AchievementsMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#FFD45C><bold>Achievements"; }
    @Override public boolean live() { return false; }

    @Override protected List<AchievementDef> entries() { return plugin.engine().content().achievements; }

    @Override
    protected void drawEntry(int slot, AchievementDef a) {
        PlayerSession s = session();
        boolean done = s.data.hasAchievement(a.id());
        if (a.hidden() && !done) {
            set(slot, ItemBuilder.of("GRAY_STAINED_GLASS_PANE").name(Fmt.DIM + "??? " + Fmt.LABEL + "(Secret)").lore(Fmt.LABEL + "Keep playing to discover it.").build());
            return;
        }
        List<String> lore = new ArrayList<>();
        lore.add(Fmt.LABEL + a.description());
        lore.add(Fmt.LINE);
        lore.add(Fmt.LABEL + "Rewards:");
        if (a.rewardCash().signum() > 0) lore.add(Fmt.DIM + "• " + Fmt.money(a.rewardCash()));
        if (a.rewardIncomeSeconds() > 0) lore.add(Fmt.DIM + "• " + Fmt.GOOD + NumberFormatter.format(com.infinite.util.BigMath.of(a.rewardIncomeSeconds())) + "s of income");
        if (a.rewardCores().signum() > 0) lore.add(Fmt.DIM + "• <#4FD8FF>⚡ " + NumberFormatter.format(a.rewardCores()) + " Energy Cores");
        for (Effect e : a.rewardEffects()) lore.add(Fmt.DIM + "• " + Fmt.VALUE + UpgradeTreeMenu.describe(e, 1));
        if (!a.rewardTitle().isEmpty()) lore.add(Fmt.DIM + "• <#FFD45C>Title: " + a.rewardTitle());
        lore.add("");
        lore.add(done ? Fmt.GOOD + "✔ Completed" : Fmt.BAD + "✖ Not completed");
        boolean titleable = done && !a.rewardTitle().isEmpty();
        if (titleable) lore.add(s.data.title().equals(a.rewardTitle()) ? Fmt.GOOD + "Title equipped (click to remove)" : Fmt.ACCENT + "▶ Click to equip title");
        set(slot, ItemBuilder.of(done ? a.icon() : "GRAY_DYE").name((a.milestone() ? "<#5CFF9D>◆ " : "") + a.name()).lore(lore).glow(done).build(),
                titleable ? c -> {
                    if (s.data.title().equals(a.rewardTitle())) { s.data.title(""); plugin.actions().send(player, "title-cleared"); }
                    else { s.data.title(a.rewardTitle()); plugin.actions().send(player, "title-set", "title", a.rewardTitle()); }
                    redraw();
                } : null);
    }

    @Override
    protected void drawControls() {
        PlayerSession s = session();
        int total = plugin.engine().content().achievements.size();
        set(4, ItemBuilder.of("GOLD_BLOCK").name("<#FFD45C><bold>" + s.data.achievements().size() + "/" + total + " completed")
                .lore(Fmt.bar(s.data.achievements().size() / (double) Math.max(1, total))).build());
        back(49, () -> new MainMenu(plugin, player).open());
    }
}
