package com.infinite.gui;

import com.infinite.Infinite;
import org.bukkit.entity.Player;

import java.util.List;

/** Menu with a 4-row content area (slots 10-16, 19-25, 28-34, 37-43) and page arrows. */
public abstract class PagedMenu<T> extends Menu {
    public static final int[] CONTENT = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};
    protected int page;

    protected PagedMenu(Infinite plugin, Player player) { super(plugin, player); }

    @Override protected int rows() { return 6; }

    protected abstract List<T> entries();

    protected abstract void drawEntry(int slot, T entry);

    /** Extra controls (header + bottom row). */
    protected abstract void drawControls();

    @Override
    protected void draw() {
        List<T> list = entries();
        int pages = Math.max(1, (list.size() + CONTENT.length - 1) / CONTENT.length);
        if (page >= pages) page = pages - 1;
        if (page < 0) page = 0;
        int start = page * CONTENT.length;
        for (int i = 0; i < CONTENT.length; i++) {
            int idx = start + i;
            if (idx < list.size()) drawEntry(CONTENT[i], list.get(idx));
        }
        if (page > 0) set(45, ItemBuilder.of("SPECTRAL_ARROW").name("<white>« Previous page").lore("<gray>Page " + page + "/" + pages).build(),
                c -> { page--; redraw(); });
        if (page < pages - 1) set(53, ItemBuilder.of("SPECTRAL_ARROW").name("<white>Next page »").lore("<gray>Page " + (page + 2) + "/" + pages).build(),
                c -> { page++; redraw(); });
        drawControls();
    }
}
