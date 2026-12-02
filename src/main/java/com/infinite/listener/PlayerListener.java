package com.infinite.listener;

import com.infinite.Infinite;
import com.infinite.engine.GameEngine;
import com.infinite.engine.PlayerSession;
import com.infinite.gui.ItemBuilder;
import com.infinite.gui.MainMenu;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

public final class PlayerListener implements Listener {
    private final Infinite plugin;
    private final NamespacedKey menuKey;

    public PlayerListener(Infinite plugin) {
        this.plugin = plugin;
        this.menuKey = new NamespacedKey(plugin, "menu_item");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        if (plugin.players().get(e.getUniqueId()) != null) {
            // a live session still owns this profile; loading now could read stale data
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.mm("<red>You are already connected to this server."));
            return;
        }
        if (!plugin.players().preload(e.getUniqueId(), e.getName())) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Text.mm("<red>INFINITE could not load your profile. Please try again shortly."));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (plugin.hub().enabled() && !p.getWorld().equals(plugin.hub().world())) p.teleport(plugin.hub().spawn());
        PlayerSession s = plugin.players().attach(p);
        if (s == null) {
            p.kick(Text.mm("<red>INFINITE profile was not loaded. Please reconnect."));
            return;
        }
        GameEngine.OfflineResult off = plugin.engine().computeOffline(s);
        if (s.data.offlinePending().signum() > 0) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                p.sendMessage(plugin.engine().content().messages.plain("offline-summary",
                        "time", NumberFormatter.duration(off.seconds()), "counted", NumberFormatter.duration(s.data.offlinePendingSeconds()),
                        "amount", NumberFormatter.format(s.data.offlinePending())));
            }, 40L);
        }
        plugin.hud().create(p);
        giveMenuItem(p);
        if (plugin.hub().enabled()) plugin.hub().addPlayer(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        plugin.hud().remove(e.getPlayer().getUniqueId(), null);
        plugin.hub().removePlayer(e.getPlayer());
        plugin.players().detach(e.getPlayer());
        plugin.players().discardPreload(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ menu item

    public void giveMenuItem(Player p) {
        var cfg = plugin.getConfig();
        if (!cfg.getBoolean("menu-item.enabled", true)) return;
        int slot = Math.max(0, Math.min(8, cfg.getInt("menu-item.slot", 8)));
        for (ItemStack it : p.getInventory().getContents()) if (isMenuItem(it)) it.setAmount(0);
        ItemStack item = ItemBuilder.of(cfg.getString("menu-item.material", "NETHER_STAR")).name(cfg.getString("menu-item.name", "INFINITE")).build();
        item.editPersistentDataContainer(pdc -> pdc.set(menuKey, PersistentDataType.BYTE, (byte) 1));
        p.getInventory().setItem(slot, item);
    }

    public boolean isMenuItem(ItemStack it) {
        return it != null && !it.isEmpty() && it.getPersistentDataContainer().has(menuKey, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isMenuItem(e.getItem())) return;
        e.setCancelled(true);
        if (plugin.players().get(e.getPlayer()) != null) new MainMenu(plugin, e.getPlayer()).open();
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (isMenuItem(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (isMenuItem(e.getMainHandItem()) || isMenuItem(e.getOffHandItem())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent e) {
        if (isMenuItem(e.getCurrentItem()) || isMenuItem(e.getCursor())) { e.setCancelled(true); return; }
        if (e.getHotbarButton() >= 0 && e.getWhoClicked() instanceof Player p
                && isMenuItem(p.getInventory().getItem(e.getHotbarButton()))) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(this::isMenuItem);
    }

    @EventHandler
    public void onRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        plugin.getServer().getScheduler().runTask(plugin, () -> giveMenuItem(e.getPlayer()));
    }

    // ------------------------------------------------------------------ chat title

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        PlayerSession s = plugin.players().get(e.getPlayer());
        if (s == null) return;
        String title = s.data.title();
        if (title.isEmpty()) return;
        Component tag = Text.mm("<dark_gray>[<#FFD45C><title></#FFD45C>]</dark_gray> ",
                net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("title", title));
        var original = e.renderer();
        e.renderer((source, displayName, message, viewer) -> tag.append(original.render(source, displayName, message, viewer)));
    }
}
