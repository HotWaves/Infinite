package com.infinite.service;

import com.infinite.Infinite;
import com.infinite.config.GameContent;
import com.infinite.engine.AutomationLogic;
import com.infinite.engine.PlayerSession;
import com.infinite.model.LayerDef;
import com.infinite.util.NumberFormatter;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.List;

/**
 * Drives automation for all online players from the single production task — no per-player tasks.
 * Each feature runs at its configured interval (shortened by automation.speed).
 */
public final class AutomationService {
    private final Infinite plugin;
    private AutomationLogic logic;

    public AutomationService(Infinite plugin) {
        this.plugin = plugin;
        this.logic = new AutomationLogic(plugin.engine());
    }

    public AutomationLogic logic() { return logic; }

    public boolean enabled(PlayerSession s, String id) {
        // auto-collect defaults on once unlocked; everything else defaults off
        return s.data.settingBool("auto." + id, id.equals("auto-collect"));
    }

    private boolean active(PlayerSession s, String id) {
        return plugin.engine().automationUnlocked(s, id) && enabled(s, id);
    }

    private List<Double> choices(String id, String key, List<Double> def) {
        GameContent.AutomationDef d = plugin.engine().content().automation.get(id);
        if (d == null) return def;
        Object o = d.options().get(key);
        if (o instanceof List<?> l && !l.isEmpty()) {
            try { return l.stream().map(x -> Double.parseDouble(String.valueOf(x))).toList(); }
            catch (NumberFormatException ignored) { return def; }
        }
        return def;
    }

    private double option(String id, String key, double def) {
        GameContent.AutomationDef d = plugin.engine().content().automation.get(id);
        if (d == null) return def;
        Object o = d.options().get(key);
        try { return o == null ? def : Double.parseDouble(String.valueOf(o)); } catch (NumberFormatException e) { return def; }
    }

    private double current(PlayerSession s, String id, String setting, List<Double> choices) {
        try {
            double v = Double.parseDouble(s.data.settingOr("auto." + id + "." + setting, String.valueOf(choices.getFirst())));
            return choices.contains(v) ? v : choices.getFirst();
        } catch (NumberFormatException e) { return choices.getFirst(); }
    }

    public String settingDescription(PlayerSession s, String id) {
        return switch (id) {
            case "auto-buy" -> "Spend " + NumberFormatter.percent(current(s, id, "budget", budgetChoices())) + " of cash per cycle";
            case "auto-prestige" -> "When reward ≥ " + current(s, id, "threshold", thresholdChoices()) + "x current cores";
            default -> null;
        };
    }

    public void cycleSetting(PlayerSession s, String id) {
        String setting;
        List<Double> ch;
        switch (id) {
            case "auto-buy" -> { setting = "budget"; ch = budgetChoices(); }
            case "auto-prestige" -> { setting = "threshold"; ch = thresholdChoices(); }
            default -> { return; }
        }
        double cur = current(s, id, setting, ch);
        double next = ch.get((ch.indexOf(cur) + 1) % ch.size());
        s.data.setting("auto." + id + "." + setting, String.valueOf(next));
    }

    private List<Double> budgetChoices() { return choices("auto-buy", "budget-choices", List.of(0.25, 0.5, 0.9, 1.0)); }

    private List<Double> thresholdChoices() { return choices("auto-prestige", "threshold-choices", List.of(0.5, 1.0, 2.0, 5.0, 10.0)); }

    private boolean due(PlayerSession s, String id, long now) {
        GameContent.AutomationDef def = plugin.engine().content().automation.get(id);
        if (def == null) return false;
        long next = s.automationNext.getOrDefault(id, 0L);
        if (now < next) return false;
        double speed = 1 + Math.max(0, s.stats().additive("automation.speed"));
        s.automationNext.put(id, now + (long) (def.intervalTicks() * 50L / speed));
        return true;
    }

    /** Called from the production task for each online player. */
    public void run(Player p, PlayerSession s) {
        long now = plugin.engine().now();
        if (active(s, "auto-buy") && due(s, "auto-buy", now)) {
            boolean smart = active(s, "smart-purchasing");
            logic.autoBuy(s, current(s, "auto-buy", "budget", budgetChoices()), smart, (int) option("auto-buy", "max-purchases-per-cycle", 3));
        }
        if (active(s, "auto-upgrade") && due(s, "auto-upgrade", now)) logic.autoUpgrade(s);
        if (active(s, "auto-prestige") && due(s, "auto-prestige", now)) {
            LayerDef first = plugin.engine().content().layers.getFirst();
            double threshold = current(s, "auto-prestige", "threshold", thresholdChoices());
            BigDecimal min = BigDecimal.valueOf(option("auto-prestige", "minimum-reward", 1));
            if (logic.shouldAutoReset(s, first, threshold, min)) plugin.actions().reset(p, first.id(), true);
        }
    }

    public void reload() { logic = new AutomationLogic(plugin.engine()); }
}
