package com.infinite.gui;

import com.infinite.Infinite;
import com.infinite.engine.PlayerSession;
import com.infinite.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Base class for every INFINITE inventory menu. The menu is the inventory's holder, so the click listener
 * can identify our menus reliably. Items are pure display — actions are bound to slots server-side and
 * never derived from item metadata.
 */
public abstract class Menu implements InventoryHolder {
    protected final Infinite plugin;
    protected final Player player;
    private Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();

    protected Menu(Infinite plugin, Player player) {
        this.plugin = plugin;
        this.player = player;
    }

    protected abstract String title();

    protected abstract int rows();

    protected abstract void draw();

    /** Menus showing live numbers redraw once per second while open. */
    public boolean live() { return true; }

    public PlayerSession session() { return plugin.players().get(player); }

    public void open() {
        if (session() == null) return;
        Component t = Text.mm(title());
        inventory = Bukkit.createInventory(this, rows() * 9, t);
        redraw();
        player.openInventory(inventory);
    }

    public void redraw() {
        if (inventory == null || session() == null) return;
        actions.clear();
        inventory.clear();
        frame();
        draw();
    }

    /** Default dark frame: filler glass everywhere, accent on the bottom row. */
    protected void frame() {
        ItemStack filler = ItemBuilder.of(plugin.theme().filler()).name(" ").build();
        ItemStack accent = ItemBuilder.of(plugin.theme().accent()).name(" ").build();
        int size = rows() * 9;
        for (int i = 0; i < size; i++) inventory.setItem(i, (i >= size - 9 || i < 9) ? accent : filler);
    }

    protected void set(int slot, ItemStack item) { set(slot, item, null); }

    protected void set(int slot, ItemStack item, Consumer<ClickType> action) {
        if (slot < 0 || slot >= inventory.getSize()) return;
        inventory.setItem(slot, item);
        if (action != null) actions.put(slot, action);
        else actions.remove(slot);
    }

    protected void clearSlot(int slot) {
        inventory.setItem(slot, null);
        actions.remove(slot);
    }

    /** Called by the listener for clicks inside the top inventory. */
    public final void click(int slot, ClickType type) {
        Consumer<ClickType> a = actions.get(slot);
        if (a == null) return;
        if (session() == null) { player.closeInventory(); return; }
        a.accept(type);
    }

    protected void back(int slot, Runnable to) {
        set(slot, ItemBuilder.of("ARROW").name("<gray>« Back").build(), c -> to.run());
    }

    @Override
    public @NotNull Inventory getInventory() { return inventory; }
}
