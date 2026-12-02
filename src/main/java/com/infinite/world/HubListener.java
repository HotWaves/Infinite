package com.infinite.world;

import com.infinite.Infinite;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Routes hub clicks and protects the hub world (no building, damage, hunger; void returns to spawn). */
public final class HubListener implements Listener {
    private final Infinite plugin;

    public HubListener(Infinite plugin) { this.plugin = plugin; }

    private HubService hub() { return plugin.hub(); }

    private boolean inHub(Player p) { return hub().enabled() && p.getWorld().equals(hub().world()); }

    private boolean builder(Player p) { return p.getGameMode() == GameMode.CREATIVE && p.hasPermission("infinite.admin"); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRightClick(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (hub().click(e.getPlayer(), e.getRightClicked(), false)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLeftClick(PrePlayerAttackEntityEvent e) {
        if (hub().isHubEntity(e.getAttacked())) {
            e.setCancelled(true);
            hub().click(e.getPlayer(), e.getAttacked(), true);
        }
    }

    // ---- building is reserved to operators, in every world

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (!e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(org.bukkit.event.player.PlayerBucketEmptyEvent e) {
        if (!e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(org.bukkit.event.player.PlayerBucketFillEvent e) {
        if (!e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHangingBreak(org.bukkit.event.hanging.HangingBreakByEntityEvent e) {
        if (e.getRemover() instanceof Player p && !p.isOp()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onHangingPlace(org.bukkit.event.hanging.HangingPlaceEvent e) {
        if (e.getPlayer() != null && !e.getPlayer().isOp()) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        // stops trampling/using hub blocks; menu item handling still runs (it checks the item itself)
        if (inHub(e.getPlayer()) && !builder(e.getPlayer()) && e.getClickedBlock() != null) e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && inHub(p)) {
            e.setCancelled(true);
            if (e.getCause() == EntityDamageEvent.DamageCause.VOID) p.teleport(hub().spawn());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && inHub(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e.getTo().getY() < 40 && inHub(e.getPlayer())) e.getPlayer().teleport(hub().spawn());
    }

    /** Players spawn directly in the hub (no flash of the old world). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawnLocation(io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent e) {
        if (hub().enabled()) e.setSpawnLocation(hub().spawn());
    }

    /** Anyone who ends up in another world (portal, plugin, command) is sent back, except admins in creative. */
    @EventHandler
    public void onWorldChange(org.bukkit.event.player.PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (!hub().enabled() || inHub(p) || builder(p)) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && !inHub(p) && !builder(p)) p.teleport(hub().spawn());
        });
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        if (hub().enabled()) e.setRespawnLocation(hub().spawn());
    }
}
