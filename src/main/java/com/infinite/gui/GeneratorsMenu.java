package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.GeneratorDef;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class GeneratorsMenu extends PagedMenu<GeneratorDef> {
    private static final String[] MODES = {"1", "10", "100", "max"};

    public GeneratorsMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#4FD8FF><bold>Generators"; }

    @Override protected List<GeneratorDef> entries() { return plugin.engine().content().generators; }

    @Override
    protected void drawEntry(int slot, GeneratorDef g) {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        long owned = s.data.owned(g.id());
        if (!e.generatorUnlocked(s, g)) {
            List<String> lore = new ArrayList<>();
            lore.add(Fmt.BAD + "Locked");
            for (String r : g.unlock().describe()) lore.add(Fmt.LABEL + "• " + r);
            set(slot, ItemBuilder.of("GRAY_STAINED_GLASS_PANE").name(Fmt.DIM + "??? " + Fmt.LABEL + "(" + net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().stripTags(g.name()) + ")").lore(lore).build());
            return;
        }
        GameEngine.Purchase q = e.quote(s, g, s.buyMode);
        BigDecimal output = s.generatorIncome(g.id());
        BigDecimal share = s.income().signum() > 0 ? BigMath.div(output, s.income()) : BigDecimal.ZERO;
        long level = g.level(owned);
        long nextMilestone = g.milestoneEvery() > 0 ? (level + 1) * g.milestoneEvery() : 0;
        List<String> lore = new ArrayList<>();
        for (String line : g.description()) lore.add(Fmt.LABEL + line);
        lore.add(Fmt.LINE);
        lore.add(Fmt.kv("Owned", NumberFormatter.format(owned)));
        lore.add(Fmt.kv("Level", level + (g.milestoneEvery() > 0 ? Fmt.DIM + " (x" + NumberFormatter.format(g.milestoneMultiplier()) + " every " + g.milestoneEvery() + ")" : "")));
        lore.add(Fmt.kv("Each produces", Fmt.money(owned > 0 ? BigMath.div(output, BigDecimal.valueOf(owned)) : BigMath.mul(g.baseProduction(), s.globalMultiplier())) + "/s"));
        lore.add(Fmt.kv("Total production", Fmt.money(output) + "/s " + Fmt.DIM + "(" + NumberFormatter.percent(share.doubleValue()) + ")"));
        if (nextMilestone > 0) {
            lore.add(Fmt.kv("Next milestone", nextMilestone + Fmt.DIM + " (" + (nextMilestone - owned) + " more)"));
            lore.add(Fmt.bar((owned % g.milestoneEvery()) / (double) g.milestoneEvery()));
        }
        lore.add(Fmt.LINE);
        String modeName = s.buyMode.equals("max") ? "MAX" : "x" + s.buyMode;
        boolean modeUnlocked = e.bulkUnlocked(s, s.buyMode);
        if (!modeUnlocked) lore.add(Fmt.BAD + "Buy " + modeName + " is locked.");
        else if (q.status() == GameEngine.Status.MAXED) lore.add(Fmt.GOOD + "Maximum owned.");
        else {
            lore.add(Fmt.kv("Buy " + modeName, (q.status() == GameEngine.Status.OK ? Fmt.GOOD : Fmt.BAD) + "$" + NumberFormatter.format(q.cost())
                    + Fmt.DIM + " (" + q.quantity() + " unit" + (q.quantity() == 1 ? "" : "s") + ")"));
            lore.add("");
            lore.add(q.status() == GameEngine.Status.OK ? Fmt.GOOD + "▶ Click to buy" : Fmt.BAD + "✖ Not enough cash");
        }
        lore.add(Fmt.DIM + "Right-click: buy 1");
        int stack = (int) Math.max(1, Math.min(64, owned));
        set(slot, ItemBuilder.of(g.icon()).name(g.name() + Fmt.DIM + "  ×" + NumberFormatter.format(owned)).lore(lore).amount(stack)
                .glow(q.status() == GameEngine.Status.OK).build(), click -> {
            String mode = click.isRightClick() && !click.isShiftClick() ? "1" : s.buyMode;
            plugin.actions().buyGenerator(player, g.id(), mode);
            redraw();
        });
    }

    @Override
    protected void drawControls() {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        set(4, ItemBuilder.of("EMERALD").name(Fmt.GOOD + "<bold>" + Fmt.money(s.data.cash()).replace(Fmt.GOOD, "")).lore(
                Fmt.kv("Income", Fmt.money(s.income()) + "/s"), Fmt.kv("Global multiplier", NumberFormatter.multiplier(s.globalMultiplier()))).build());
        int[] slots = {47, 48, 50, 51};
        for (int i = 0; i < MODES.length; i++) {
            String m = MODES[i];
            boolean unlocked = e.bulkUnlocked(s, m);
            boolean selected = s.buyMode.equals(m);
            String label = m.equals("max") ? "MAX" : "x" + m;
            List<String> lore = new ArrayList<>();
            if (!unlocked) {
                lore.add(Fmt.BAD + "Locked");
                var req = e.content().settings.bulkRequirements().get(m);
                if (req != null) for (String r : req.describe()) lore.add(Fmt.LABEL + "• " + r.replace("Flag:unlock.", "Upgrade: "));
            } else lore.add(selected ? Fmt.GOOD + "Selected" : Fmt.LABEL + "Click to select");
            set(slots[i], ItemBuilder.of(!unlocked ? "GRAY_DYE" : selected ? "LIME_DYE" : "WHITE_DYE")
                    .name((selected ? Fmt.GOOD : Fmt.VALUE) + "<bold>Buy " + label).lore(lore).glow(selected).build(), c -> {
                if (unlocked) { s.buyMode = m; redraw(); }
                else plugin.actions().error(player, "locked");
            });
        }
        back(49, () -> new MainMenu(plugin, player).open());
    }
}
