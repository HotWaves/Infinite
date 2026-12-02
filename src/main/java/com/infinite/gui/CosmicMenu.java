package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.CosmicGeneratorDef;
import com.infinite.model.Currency;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Singularity layer: Cosmic Generators cascade, Dark Matter and the Dimensional Multiplier. */
public final class CosmicMenu extends Menu {
    public CosmicMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#FFD45C><bold>Cosmos"; }
    @Override protected int rows() { return 5; }

    @Override
    protected void draw() {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        set(4, ItemBuilder.of("END_PORTAL_FRAME").name("<#FFD45C><bold>Dimensional Multiplier").lore(
                Fmt.kv("Multiplier", NumberFormatter.multiplier(e.dimensionalMultiplier(s))),
                Fmt.kv("Dark Matter", "<#8A7BFF>● " + NumberFormatter.format(s.data.balance(Currency.DARK_MATTER))),
                Fmt.kv("Exponent", NumberFormatter.format(BigMath.of(e.dimensionExponent(s)))),
                Fmt.kv("Cosmic Essence", "<#FFD45C>✦ " + NumberFormatter.format(s.data.balance(Currency.COSMIC_ESSENCE))),
                "", Fmt.LABEL + "(1 + log10(1 + Dark Matter)) ^ exponent").build());
        List<CosmicGeneratorDef> gens = e.content().cosmicGenerators;
        int[] slots = {19, 21, 23, 25, 20, 22, 24};
        for (int i = 0; i < gens.size() && i < slots.length; i++) {
            CosmicGeneratorDef g = gens.get(i);
            boolean unlocked = e.meets(s, g.unlock());
            List<String> lore = new ArrayList<>();
            for (String l : g.description()) lore.add(Fmt.LABEL + l);
            lore.add(Fmt.LINE);
            lore.add(Fmt.kv("Tier", String.valueOf(g.tier())));
            lore.add(Fmt.kv("Amount", NumberFormatter.format(s.data.cosmicAmount(g.id())) + Fmt.DIM + " (" + s.data.cosmicBought(g.id()) + " bought)"));
            lore.add(Fmt.kv("Produces", NumberFormatter.format(g.production()) + (g.tier() == 1 ? " Dark Matter" : " tier " + (g.tier() - 1)) + " /s each"));
            if (!unlocked) {
                lore.add(Fmt.BAD + "Locked:");
                for (String r : g.unlock().describe()) lore.add(Fmt.LABEL + "• " + r);
            } else {
                lore.add(Fmt.kv("Cost x1", Fmt.amount(Currency.COSMIC_ESSENCE, e.cosmicCost(s, g, 1))));
                lore.add(Fmt.kv("Cost x10", Fmt.amount(Currency.COSMIC_ESSENCE, e.cosmicCost(s, g, 10))));
                lore.add("");
                lore.add(Fmt.GOOD + "▶ Left-click: buy 1  " + Fmt.DIM + "| Right-click: buy 10");
            }
            set(slots[i], ItemBuilder.of(unlocked ? g.icon() : "BARRIER").name(g.name()).lore(lore).build(), unlocked ? c -> {
                plugin.actions().buyCosmic(player, g.id(), c.isRightClick() ? 10 : 1);
                redraw();
            } : null);
        }
        set(31, ItemBuilder.of("NETHER_STAR").name("<#FFD45C><bold>Reality Upgrades").lore(Fmt.GOOD + "▶ Click to open").build(),
                c -> new UpgradeTreeMenu(plugin, player, "reality", null, null).open());
        back(40, () -> new MainMenu(plugin, player).open());
    }
}
