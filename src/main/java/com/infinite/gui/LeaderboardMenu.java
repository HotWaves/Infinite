package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.service.LeaderboardService;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public final class LeaderboardMenu extends Menu {
    public LeaderboardMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected String title() { return "<dark_gray>» <#4FD8FF><bold>Leaderboards"; }
    @Override protected int rows() { return 5; }
    @Override public boolean live() { return false; }

    @Override
    protected void draw() {
        LeaderboardService lb = plugin.leaderboards();
        int[] slots = {19, 20, 21, 23, 24, 25};
        String[] icons = {"GOLD_BLOCK", "SEA_LANTERN", "CHEST", "BEACON", "AMETHYST_CLUSTER", "DRAGON_EGG"};
        for (int i = 0; i < LeaderboardService.Category.values().length && i < slots.length; i++) {
            LeaderboardService.Category c = LeaderboardService.Category.values()[i];
            List<String> lore = new ArrayList<>();
            List<LeaderboardService.Entry> top = lb.top(c);
            if (top.isEmpty()) lore.add(Fmt.LABEL + "No entries yet.");
            int rank = 1;
            for (LeaderboardService.Entry e : top) {
                String color = rank == 1 ? "<#FFD45C>" : rank == 2 ? "<#C7C7C7>" : rank == 3 ? "<#FF9D5C>" : Fmt.LABEL;
                boolean me = e.name().equalsIgnoreCase(player.getName());
                lore.add(color + "#" + rank + " " + (me ? Fmt.GOOD + "<bold>" : Fmt.VALUE) + e.name() + (me ? "</bold>" : "") + Fmt.DIM + " — " + Fmt.VALUE + e.display());
                rank++;
            }
            lore.add("");
            lore.add(Fmt.DIM + "Updated every " + lb.refreshSeconds() + "s");
            set(slots[i], ItemBuilder.of(icons[i]).name(Fmt.ACCENT + "<bold>" + c.display).lore(lore).build());
        }
        back(40, () -> new MainMenu(plugin, player).open());
    }
}
