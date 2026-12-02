package com.infinite.world;

import com.infinite.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One boss bar per player that summarises every machine currently being built, so construction progress
 * never fights the tutorial for the action bar and several builds at once show as a single line.
 */
final class BuildBar {
    private record Job(String name, String verb, double progress) {}

    private final Plugin plugin;
    private final Map<UUID, Map<String, Job>> jobs = new HashMap<>();
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, Integer> hideToken = new HashMap<>();

    BuildBar(Plugin plugin) { this.plugin = plugin; }

    void progress(Player p, String key, String name, String verb, double f) {
        jobs.computeIfAbsent(p.getUniqueId(), k -> new LinkedHashMap<>()).put(key, new Job(name, verb, Math.max(0, Math.min(1, f))));
        render(p, null);
    }

    void finish(Player p, String key, String doneText) {
        Map<String, Job> m = jobs.get(p.getUniqueId());
        if (m != null) m.remove(key);
        render(p, doneText);
    }

    private void render(Player p, String doneText) {
        UUID id = p.getUniqueId();
        Map<String, Job> m = jobs.getOrDefault(id, Map.of());
        BossBar bar = bars.computeIfAbsent(id, k -> BossBar.bossBar(Text.mm(""), 0f, BossBar.Color.BLUE, BossBar.Overlay.NOTCHED_20));
        if (m.isEmpty()) {
            if (doneText == null) { hide(p); return; }
            bar.name(Text.mm("<#7FE8B6><bold>✔ " + doneText));
            bar.progress(1f);
            bar.color(BossBar.Color.GREEN);
            p.showBossBar(bar);
            int token = hideToken.merge(id, 1, Integer::sum);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (token == hideToken.getOrDefault(id, 0) && jobs.getOrDefault(id, Map.of()).isEmpty()) hide(p);
            }, 50L);
            return;
        }
        hideToken.merge(id, 1, Integer::sum);
        double avg = m.values().stream().mapToDouble(Job::progress).average().orElse(0);
        String title;
        if (m.size() == 1) {
            Job j = m.values().iterator().next();
            title = "<#7FD4FF>" + j.verb() + " <white>" + Text.escape(j.name()) + " <#8C93A8>· <white>" + Math.round(avg * 100) + "%";
        } else {
            title = "<#7FD4FF>Building <white>" + m.size() + " machines <#8C93A8>· <white>" + Math.round(avg * 100) + "%";
        }
        bar.name(Text.mm(title));
        bar.progress((float) avg);
        bar.color(BossBar.Color.BLUE);
        p.showBossBar(bar);
    }

    void hide(Player p) {
        BossBar b = bars.get(p.getUniqueId());
        if (b != null) p.hideBossBar(b);
    }

    void clear(Player p) {
        hide(p);
        jobs.remove(p.getUniqueId());
        bars.remove(p.getUniqueId());
        hideToken.remove(p.getUniqueId());
    }
}
