package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.config.GameContent;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Currency;
import com.infinite.model.UpgradeDef;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.util.List;

public final class ResearchMenu extends Menu {
    public ResearchMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#B98CFF><bold>Research"; }
    @Override protected int rows() { return 5; }

    @Override
    protected void draw() {
        PlayerSession s = session();
        set(4, ItemBuilder.of("ENCHANTING_TABLE").name("<#B98CFF><bold>Research Points").lore(
                Fmt.kv("Balance", "<#B98CFF>✎ " + NumberFormatter.format(s.data.balance(Currency.RESEARCH_POINTS))),
                Fmt.kv("Rate", NumberFormatter.format(s.researchRate()) + "/s"),
                Fmt.LABEL + "Rate grows with log10 of your income.").build());
        int[] slots = {19, 21, 23, 25};
        int i = 0;
        for (GameContent.ResearchBranch b : plugin.engine().content().researchBranches.values()) {
            if (i >= slots.length) break;
            List<UpgradeDef> nodes = plugin.engine().content().researchBranch(b.id());
            int total = 0, done = 0;
            for (UpgradeDef u : nodes) {
                int max = Math.max(1, u.maxLevel());
                total += max;
                done += Math.min(max, s.data.level(u.id()));
            }
            boolean complete = plugin.engine().branchComplete(s.data, b.id());
            set(slots[i++], ItemBuilder.of(b.icon()).name(b.color() + "<bold>" + b.name()).lore(
                    Fmt.LABEL + b.description(), "", Fmt.kv("Nodes", String.valueOf(nodes.size())), Fmt.bar(total == 0 ? 0 : done / (double) total),
                    complete ? Fmt.GOOD + "✔ Branch complete" : "", "", Fmt.GOOD + "▶ Click to open").glow(complete).build(),
                    c -> new UpgradeTreeMenu(plugin, player, "research", b.id(), null).open());
        }
        back(40, () -> new MainMenu(plugin, player).open());
    }
}
