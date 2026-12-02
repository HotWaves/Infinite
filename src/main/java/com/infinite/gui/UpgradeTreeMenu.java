package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.Effect;
import com.infinite.model.UpgradeDef;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Generic menu for any upgrade tree (cash upgrades, Energy Shop, research branch, Quantum, Reality).
 * Optional filters: research branch, cash-upgrade category tab.
 */
public final class UpgradeTreeMenu extends PagedMenu<UpgradeDef> {
    private static final String[][] CATEGORIES = {{"production", "REDSTONE", "Production"}, {"economy", "EMERALD", "Economy"}, {"automation", "OBSERVER", "Automation"}};
    private final String tree;
    private final String branch;
    private String category;

    public UpgradeTreeMenu(Infinite plugin, Player player, String tree, String branch, String category) {
        super(plugin, player);
        this.tree = tree;
        this.branch = branch;
        this.category = category;
    }

    @Override
    protected String title() {
        return switch (tree) {
            case "upgrades" -> "<dark_gray>» <#4FD8FF><bold>Upgrades";
            case "prestige_shop" -> "<dark_gray>» <#4FD8FF><bold>Energy Shop";
            case "quantum" -> "<dark_gray>» <#FF6BE6><bold>Quantum Upgrades";
            case "reality" -> "<dark_gray>» <#FFD45C><bold>Reality Upgrades";
            case "research" -> {
                var b = plugin.engine().content().researchBranches.get(branch);
                yield "<dark_gray>» <#B98CFF><bold>Research</bold> <dark_gray>/ " + (b == null ? "" : b.color() + b.name());
            }
            default -> "<dark_gray>» " + tree;
        };
    }

    @Override
    protected List<UpgradeDef> entries() {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        List<UpgradeDef> out = new ArrayList<>();
        for (UpgradeDef u : e.content().tree(tree)) {
            if (branch != null && !branch.equals(u.branch())) continue;
            if (category != null && !category.equalsIgnoreCase(u.category())) continue;
            if (tree.equals("upgrades") && !e.upgradeVisible(s, u) && !e.prerequisitesMet(s, u)) continue; // hide far-future cash upgrades
            out.add(u);
        }
        return out;
    }

    @Override
    protected void drawEntry(int slot, UpgradeDef u) {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        int level = s.data.level(u.id());
        GameEngine.Status st = e.upgradeStatus(s, u);
        List<String> lore = new ArrayList<>();
        for (String l : u.description()) lore.add(Fmt.LABEL + l);
        lore.add(Fmt.LINE);
        lore.add(Fmt.kv("Level", level + (u.maxLevel() > 0 ? Fmt.DIM + " / " + u.maxLevel() : Fmt.DIM + " / ∞")));
        if (u.maxLevel() > 1) lore.add(Fmt.bar(level / (double) u.maxLevel()));
        if (level > 0) {
            List<String> eff = new ArrayList<>();
            for (Effect ef : u.effects()) eff.add(describe(ef, level));
            lore.add(Fmt.kv("Current", String.join(Fmt.DIM + ", " + Fmt.VALUE, eff)));
        }
        if (!u.prerequisites().isEmpty()) {
            lore.add(Fmt.LABEL + "Requires:");
            for (var pre : u.prerequisites().entrySet()) {
                UpgradeDef p = e.content().upgradeById.get(pre.getKey());
                boolean ok = s.data.level(pre.getKey()) >= pre.getValue();
                lore.add((ok ? Fmt.GOOD + "✔ " : Fmt.BAD + "✖ ") + Fmt.VALUE + (p == null ? pre.getKey() : net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().stripTags(p.name()))
                        + (pre.getValue() > 1 ? Fmt.DIM + " Lv " + pre.getValue() : ""));
            }
        }
        if (!u.unlock().isEmpty() && !e.meets(s, u.unlock())) {
            for (String r : u.unlock().describe()) lore.add(Fmt.BAD + "✖ " + Fmt.VALUE + r);
        }
        lore.add(Fmt.LINE);
        String icon = u.icon();
        switch (st) {
            case MAXED -> lore.add(Fmt.GOOD + "✔ Maxed");
            case LOCKED, PREREQUISITE -> { lore.add(Fmt.BAD + "Locked"); icon = "GRAY_DYE"; }
            default -> {
                lore.add(Fmt.kv("Cost", Fmt.amount(u.currency(), e.upgradeCost(s, u))));
                lore.add("");
                lore.add(st == GameEngine.Status.OK ? Fmt.GOOD + "▶ Click to purchase" : Fmt.BAD + "✖ Cannot afford");
            }
        }
        set(slot, ItemBuilder.of(icon).name(u.name()).lore(lore).amount(Math.max(1, level)).glow(st == GameEngine.Status.OK || st == GameEngine.Status.MAXED).build(),
                c -> { plugin.actions().buyUpgrade(player, u.id()); redraw(); });
    }

    static String describe(Effect ef, int level) {
        String stat = ef.stat();
        return switch (ef.mode()) {
            case FLAG -> "Unlocked";
            case MULT -> "x" + NumberFormatter.format(com.infinite.util.BigMath.pow(com.infinite.util.BigMath.of(ef.value()), level)) + " " + Fmt.DIM + statName(stat);
            case ADD -> {
                double v = ef.value() * level;
                boolean pct = !(stat.startsWith("storage") || stat.startsWith("offline.hours") || stat.startsWith("overclock.") || stat.startsWith("dimension"));
                yield "+" + (pct ? NumberFormatter.percent(v) : NumberFormatter.format(com.infinite.util.BigMath.of(v))) + " " + Fmt.DIM + statName(stat);
            }
        };
    }

    static String statName(String stat) {
        return stat.replace("production.gen.", "").replace('_', ' ').replace('.', ' ');
    }

    @Override
    protected void drawControls() {
        PlayerSession s = session();
        var tr = plugin.engine().content().tree(tree);
        com.infinite.model.Currency cur = tr.isEmpty() ? com.infinite.model.Currency.CASH : tr.getFirst().currency();
        set(4, ItemBuilder.of("EMERALD").name(Fmt.amount(cur, s.data.balance(cur))).lore(
                cur == com.infinite.model.Currency.ENERGY_CORES ? List.of(Fmt.LABEL + "Each unspent core boosts production.") : List.of()).build());
        if (tree.equals("upgrades")) {
            int[] slots = {47, 48, 50};
            for (int i = 0; i < CATEGORIES.length; i++) {
                String[] c = CATEGORIES[i];
                boolean sel = c[0].equals(category);
                set(slots[i], ItemBuilder.of(c[1]).name((sel ? Fmt.GOOD : Fmt.VALUE) + "<bold>" + c[2]).lore(sel ? Fmt.GOOD + "Selected" : Fmt.LABEL + "Click to view")
                        .glow(sel).build(), click -> { category = c[0]; page = 0; redraw(); });
            }
        }
        back(49, () -> {
            if (tree.equals("research")) new ResearchMenu(plugin, player).open();
            else if (tree.equals("reality")) new CosmicMenu(plugin, player).open();
            else new MainMenu(plugin, player).open();
        });
    }
}
