package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.data.PlayerData;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.model.LayerDef;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Overview of all reset layers (Prestige / Ascension / Singularity / any configured layer). */
public final class LayersMenu extends Menu {
    public LayersMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#4FD8FF><bold>Progression Layers"; }
    @Override protected int rows() { return 5; }

    @Override
    protected void draw() {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        List<LayerDef> layers = e.content().layers;
        int[] slots = layers.size() <= 3 ? new int[]{20, 22, 24} : new int[]{19, 20, 21, 22, 23, 24, 25};
        for (int i = 0; i < layers.size() && i < slots.length; i++) {
            LayerDef l = layers.get(i);
            set(slots[i], layerItem(s, l), c -> confirm(l));
        }
        set(4, ItemBuilder.of("BEACON").name(Fmt.ACCENT + "<bold>Reset Layers").lore(
                Fmt.LABEL + "Each layer resets earlier progress", Fmt.LABEL + "for a permanent currency.",
                Fmt.LABEL + "Rewards are based on lifetime progress:", Fmt.LABEL + "you only ever receive the difference.").build());
        back(40, () -> new MainMenu(plugin, player).open());
    }

    private org.bukkit.inventory.ItemStack layerItem(PlayerSession s, LayerDef l) {
        GameEngine e = plugin.engine();
        PlayerData d = s.data;
        boolean unlocked = e.layerUnlocked(s, l);
        BigDecimal pending = e.pendingReward(s, l);
        List<String> lore = new ArrayList<>();
        lore.add(Fmt.kv("Times performed", NumberFormatter.format(d.counterLong(l.id() + "_count"))));
        lore.add(Fmt.kv(l.currency().display, Fmt.amount(l.currency(), d.balance(l.currency()))));
        lore.add(Fmt.kv("Expected reward", l.currency().color + "+" + NumberFormatter.format(pending)));
        lore.add(Fmt.kv("Progress metric", NumberFormatter.format(d.counter(l.metricCounter())) + Fmt.DIM + " (" + l.metricCounter().replace('_', ' ') + ")"));
        lore.add(Fmt.kv("Next reward at", NumberFormatter.format(e.nextRewardAt(s, l))));
        if (!unlocked) {
            lore.add("");
            lore.add(Fmt.BAD + "Locked — requires:");
            for (String r : l.unlock().describe()) lore.add(Fmt.LABEL + "• " + r);
        }
        lore.add(Fmt.LINE);
        lore.add(Fmt.BAD + "Resets:");
        for (String r : l.resets()) lore.add(Fmt.DIM + "• " + Fmt.LABEL + prettyReset(r));
        lore.add(Fmt.GOOD + "Keeps:");
        for (String k : l.keeps()) lore.add(Fmt.DIM + "• " + Fmt.LABEL + k);
        lore.add("");
        boolean ready = unlocked && pending.compareTo(l.minimumReward()) >= 0 && pending.signum() > 0;
        lore.add(ready ? Fmt.GOOD + "▶ Click to " + l.name() : Fmt.BAD + "✖ Not ready");
        return ItemBuilder.of(unlocked ? l.icon() : "BARRIER").name(l.color() + "<bold>" + l.name()).lore(lore).glow(ready).build();
    }

    static String prettyReset(String r) {
        String x = r.toLowerCase(java.util.Locale.ROOT);
        if (x.startsWith("tree:")) return switch (x.substring(5)) {
            case "upgrades" -> "Cash upgrades";
            case "prestige_shop" -> "Energy Shop upgrades";
            case "quantum" -> "Quantum upgrades";
            case "research" -> "Research";
            case "reality" -> "Reality upgrades";
            default -> x.substring(5);
        };
        if (x.startsWith("currency:")) return com.infinite.model.Currency.parse(r.substring(9)).display;
        if (x.startsWith("counter:")) return "Progress: " + r.substring(8).replace('_', ' ');
        return switch (x) {
            case "cash" -> "Cash";
            case "uncollected" -> "Stored earnings";
            case "generators" -> "Generators";
            case "run" -> "Run timer";
            case "overclock" -> "Overclock timer";
            case "cosmic" -> "Cosmic generators";
            default -> r;
        };
    }

    private void confirm(LayerDef l) {
        PlayerSession s = session();
        GameEngine e = plugin.engine();
        BigDecimal pending = e.pendingReward(s, l);
        if (!e.layerUnlocked(s, l) || pending.signum() <= 0 || pending.compareTo(l.minimumReward()) < 0) {
            plugin.actions().error(player, "reset-not-ready", "layer", l.name());
            return;
        }
        List<String> details = new ArrayList<>();
        details.add(Fmt.kv("You will gain", l.currency().color + "+" + NumberFormatter.format(pending) + " " + l.currency().display));
        details.add("");
        details.add(Fmt.BAD + "This will reset:");
        for (String r : l.resets()) details.add(Fmt.DIM + "• " + Fmt.LABEL + prettyReset(r));
        details.add("");
        details.add(Fmt.BAD + "<bold>This cannot be undone.");
        new ConfirmMenu(plugin, player, l.color() + "<bold>" + l.name() + "?", details,
                () -> plugin.actions().reset(player, l.id(), false),
                () -> new LayersMenu(plugin, player).open()).open();
    }
}
