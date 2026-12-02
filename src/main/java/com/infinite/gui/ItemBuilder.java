package com.infinite.gui;

import com.infinite.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Fluent ItemStack builder using MiniMessage text (italics off). */
public final class ItemBuilder {
    private final ItemStack item;
    private Component name;
    private final List<Component> lore = new ArrayList<>();
    private boolean glow;

    private ItemBuilder(Material m) { item = new ItemStack(m); }

    public static ItemBuilder of(Material m) { return new ItemBuilder(m); }

    public static ItemBuilder of(String material) { return new ItemBuilder(material(material)); }

    public static Material material(String name) {
        if (name == null) return Material.PAPER;
        Material m = Material.matchMaterial(name.toUpperCase(Locale.ROOT));
        return m != null && m.isItem() && !m.isAir() ? m : Material.PAPER;
    }

    public ItemBuilder name(String mm) { this.name = Text.item(mm); return this; }

    public ItemBuilder lore(String... lines) { for (String l : lines) lore.add(Text.item(l)); return this; }

    public ItemBuilder lore(List<String> lines) { for (String l : lines) lore.add(Text.item(l)); return this; }

    public ItemBuilder amount(int a) { item.setAmount(Math.max(1, Math.min(99, a))); return this; }

    public ItemBuilder glow(boolean g) { this.glow = g; return this; }

    public ItemStack build() {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (name != null) meta.displayName(name);
            if (!lore.isEmpty()) meta.lore(lore);
            if (glow) meta.setEnchantmentGlintOverride(true);
            meta.addItemFlags(ItemFlag.values());
            item.setItemMeta(meta);
        }
        return item;
    }
}
