package com.infinite.command;

import com.infinite.Infinite;
import com.infinite.engine.PlayerSession;
import com.infinite.gui.AchievementsMenu;
import com.infinite.gui.AutomationMenu;
import com.infinite.gui.GeneratorsMenu;
import com.infinite.gui.LayersMenu;
import com.infinite.gui.LeaderboardMenu;
import com.infinite.gui.MainMenu;
import com.infinite.gui.ResearchMenu;
import com.infinite.gui.StatsMenu;
import com.infinite.gui.UpgradeTreeMenu;
import com.infinite.model.Currency;
import com.infinite.util.BigMath;
import com.infinite.util.NumberFormatter;
import com.infinite.util.Text;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** /infinite — player and admin commands. */
public final class InfiniteCommand implements BasicCommand {
    public static final String PERM_PLAY = "infinite.play";
    public static final String PERM_ADMIN = "infinite.admin";
    private static final List<String> PLAYER_SUBS = List.of("menu", "generators", "upgrades", "prestige", "research", "automation",
            "stats", "achievements", "leaderboard", "collect", "overclock", "hud", "help");
    private static final List<String> ADMIN_SUBS = List.of("give", "set", "reload", "reset", "debug", "event", "selftest");

    private final Infinite plugin;
    private final Map<UUID, Long> resetConfirm = new HashMap<>();

    public InfiniteCommand(Infinite plugin) { this.plugin = plugin; }

    @Override
    public String permission() { return PERM_PLAY; }

    private void msg(CommandSender s, String key, String... args) { s.sendMessage(plugin.engine().content().messages.get(key, args)); }

    @Override
    public void execute(CommandSourceStack stack, String[] args) {
        CommandSender sender = stack.getSender();
        String sub = args.length == 0 ? "menu" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("admin")) { admin(sender, Arrays.copyOfRange(args, 1, args.length)); return; }
        if (sub.equals("help")) {
            plugin.engine().content().messages.list("help").forEach(l -> sender.sendMessage(Text.mm(l)));
            if (sender.hasPermission(PERM_ADMIN)) plugin.engine().content().messages.list("admin-help").forEach(l -> sender.sendMessage(Text.mm(l)));
            return;
        }
        if (!(sender instanceof Player p)) { msg(sender, "player-only"); return; }
        if (plugin.players().get(p) == null) { msg(p, "not-loaded"); return; }
        switch (sub) {
            case "menu" -> new MainMenu(plugin, p).open();
            case "generators", "gens" -> new GeneratorsMenu(plugin, p).open();
            case "upgrades" -> new UpgradeTreeMenu(plugin, p, "upgrades", null, "production").open();
            case "prestige", "layers" -> new LayersMenu(plugin, p).open();
            case "research" -> {
                PlayerSession s = plugin.players().get(p);
                if (plugin.engine().meets(s, plugin.engine().content().researchPoints.unlock())) new ResearchMenu(plugin, p).open();
                else msg(p, "locked");
            }
            case "automation" -> new AutomationMenu(plugin, p).open();
            case "stats" -> new StatsMenu(plugin, p).open();
            case "achievements" -> new AchievementsMenu(plugin, p).open();
            case "leaderboard", "leaderboards", "top" -> new LeaderboardMenu(plugin, p).open();
            case "collect" -> plugin.actions().collect(p);
            case "overclock" -> plugin.actions().overclock(p);
            case "hud" -> plugin.hud().toggle(p);
            default -> plugin.engine().content().messages.list("help").forEach(l -> p.sendMessage(Text.mm(l)));
        }
    }

    // ================================================================== admin

    private void admin(CommandSender sender, String[] a) {
        if (!sender.hasPermission(PERM_ADMIN)) { msg(sender, "no-permission"); return; }
        if (a.length == 0) { plugin.engine().content().messages.list("admin-help").forEach(l -> sender.sendMessage(Text.mm(l))); return; }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                long t = System.currentTimeMillis();
                String err = plugin.reloadContent();
                if (err == null) msg(sender, "reloaded", "ms", String.valueOf(System.currentTimeMillis() - t));
                else msg(sender, "reload-failed", "error", Text.escape(err));
            }
            case "give", "set" -> giveOrSet(sender, a, a[0].equalsIgnoreCase("set"));
            case "reset" -> reset(sender, a);
            case "debug" -> debug(sender, a);
            case "event" -> event(sender, a);
            case "selftest" -> new com.infinite.service.SelfTest(plugin).run(line -> sender.sendMessage(Text.mm(line)));
            default -> plugin.engine().content().messages.list("admin-help").forEach(l -> sender.sendMessage(Text.mm(l)));
        }
    }

    private void giveOrSet(CommandSender sender, String[] a, boolean set) {
        if (a.length < 4) { plugin.engine().content().messages.list("admin-help").forEach(l -> sender.sendMessage(Text.mm(l))); return; }
        Currency c;
        try { c = Currency.parse(a[2]); }
        catch (IllegalArgumentException e) {
            msg(sender, "invalid-currency", "value", Text.escape(a[2]), "list", String.join(", ", Arrays.stream(Currency.values()).map(Enum::name).toList()));
            return;
        }
        BigDecimal amount;
        try {
            amount = BigMath.parse(a[3]);
            if (amount.signum() < 0) throw new NumberFormatException();
        } catch (NumberFormatException e) { msg(sender, "invalid-number", "value", Text.escape(a[3])); return; }
        String key = set ? "admin-set" : "admin-given";
        String[] args = {"amount", NumberFormatter.format(amount), "currency", c.display, "player", a[1]};
        Player online = Bukkit.getPlayerExact(a[1]);
        if (online != null) {
            PlayerSession s = plugin.players().get(online);
            if (s == null) { msg(sender, "not-loaded"); return; }
            if (set) s.data.setBalance(c, amount); else s.data.addBalance(c, amount);
            s.invalidate();
            plugin.engine().refresh(s);
            msg(sender, key, args);
            return;
        }
        withOfflineUuid(sender, a[1], uuid -> plugin.players().editOffline(uuid, d -> {
            if (set) d.setBalance(c, amount); else d.addBalance(c, amount);
        }).whenComplete((ok, err) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (err != null || !Boolean.TRUE.equals(ok)) msg(sender, "unknown-player", "player", Text.escape(a[1]));
            else msg(sender, key, args);
        })));
    }

    private void withOfflineUuid(CommandSender sender, String name, java.util.function.Consumer<UUID> then) {
        plugin.executor().io(() -> {
            try { return plugin.database().findByName(name).orElse(null); }
            catch (Exception e) { return null; }
        }).thenAccept(uuid -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (uuid == null) msg(sender, "unknown-player", "player", Text.escape(name));
            else then.accept(uuid);
        }));
    }

    private void reset(CommandSender sender, String[] a) {
        if (a.length < 2) { plugin.engine().content().messages.list("admin-help").forEach(l -> sender.sendMessage(Text.mm(l))); return; }
        String name = a[1];
        UUID senderKey = sender instanceof Player p ? p.getUniqueId() : new UUID(0, 0);
        long now = System.currentTimeMillis();
        Long pending = resetConfirm.get(senderKey);
        String token = name.toLowerCase(Locale.ROOT);
        if (pending == null || now - pending > 10_000 || !token.equals(resetTarget.get(senderKey))) {
            resetConfirm.put(senderKey, now);
            resetTarget.put(senderKey, token);
            msg(sender, "admin-reset-confirm", "player", Text.escape(name));
            return;
        }
        resetConfirm.remove(senderKey);
        resetTarget.remove(senderKey);
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            if (online.getOpenInventory().getTopInventory().getHolder(false) instanceof com.infinite.gui.Menu) online.closeInventory();
            plugin.players().replaceWithFresh(online);
            plugin.hud().remove(online.getUniqueId(), online);
            plugin.hud().create(online);
            msg(sender, "admin-reset", "player", online.getName());
            return;
        }
        withOfflineUuid(sender, name, uuid -> plugin.executor().io(() -> {
            try { plugin.database().delete(uuid); return true; } catch (Exception e) { return false; }
        }).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> msg(sender, ok ? "admin-reset" : "unknown-player", "player", Text.escape(name)))));
    }

    private final Map<UUID, String> resetTarget = new HashMap<>();

    private void debug(CommandSender sender, String[] a) {
        if (a.length < 2) return;
        Player p = Bukkit.getPlayerExact(a[1]);
        PlayerSession s = p == null ? null : plugin.players().get(p);
        if (s == null) { msg(sender, "unknown-player", "player", Text.escape(a[1])); return; }
        var d = s.data;
        var e = plugin.engine();
        List<String> out = new ArrayList<>();
        out.add("<gradient:#4FD8FF:#B98CFF><bold>DEBUG</bold></gradient> <white>" + d.name() + " <gray>" + d.uuid());
        out.add("<gray>cash <white>" + d.cash() + " <gray>stored <white>" + d.uncollected() + " <gray>offline <white>" + d.offlinePending());
        out.add("<gray>income <white>" + s.income() + " <gray>raw <white>" + s.rawIncome() + " <gray>global <white>" + s.globalMultiplier());
        out.add("<gray>currencies <white>" + d.currencies());
        out.add("<gray>generators <white>" + d.generators());
        out.add("<gray>upgrades <white>" + d.upgrades());
        out.add("<gray>counters <white>" + d.counters());
        out.add("<gray>flags <white>" + s.stats().flags());
        out.add("<gray>settings <white>" + d.settings());
        out.add("<gray>cosmic <white>" + d.cosmicAmounts() + " <gray>bought <white>" + d.cosmicBoughtMap());
        out.add("<gray>achievements <white>" + d.achievements().size() + " <gray>dirty <white>" + d.dirty());
        for (var l : e.content().layers) out.add("<gray>" + l.id() + " pending <white>" + e.pendingReward(s, l) + " <gray>unlocked <white>" + e.layerUnlocked(s, l));
        for (String line : out) sender.sendMessage(Text.mm(line));
    }

    private void event(CommandSender sender, String[] a) {
        if (a.length >= 2 && a[1].equalsIgnoreCase("stop")) {
            plugin.engine().stopEvent();
            Bukkit.broadcast(plugin.engine().content().messages.get("event-stopped"));
            return;
        }
        if (a.length < 3) { plugin.engine().content().messages.list("admin-help").forEach(l -> sender.sendMessage(Text.mm(l))); return; }
        try {
            BigDecimal mult = BigMath.parse(a[1]);
            long minutes = Long.parseLong(a[2]);
            if (mult.signum() <= 0 || minutes <= 0 || minutes > 7 * 24 * 60) throw new NumberFormatException();
            plugin.engine().startEvent(mult, minutes * 60_000);
            Bukkit.broadcast(plugin.engine().content().messages.get("event-started", "multiplier", NumberFormatter.format(mult),
                    "duration", NumberFormatter.duration(minutes * 60)));
        } catch (NumberFormatException e) {
            msg(sender, "invalid-number", "value", Text.escape(String.join(" ", Arrays.copyOfRange(a, 1, a.length))));
        }
    }

    // ================================================================== tab completion

    @Override
    public Collection<String> suggest(CommandSourceStack stack, String[] args) {
        CommandSender sender = stack.getSender();
        boolean admin = sender.hasPermission(PERM_ADMIN);
        if (args.length <= 1) {
            List<String> l = new ArrayList<>(PLAYER_SUBS);
            if (admin) l.add("admin");
            return filter(l, args.length == 0 ? "" : args[0]);
        }
        if (!args[0].equalsIgnoreCase("admin") || !admin) return List.of();
        if (args.length == 2) return filter(ADMIN_SUBS, args[1]);
        String sub = args[1].toLowerCase(Locale.ROOT);
        if (args.length == 3 && List.of("give", "set", "reset", "debug").contains(sub))
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
        if (args.length == 4 && (sub.equals("give") || sub.equals("set")))
            return filter(Arrays.stream(Currency.values()).map(c -> c.name().toLowerCase(Locale.ROOT)).toList(), args[3]);
        if (args.length == 5 && (sub.equals("give") || sub.equals("set"))) return List.of("1000", "1M", "1e12");
        if (args.length == 3 && sub.equals("event")) return filter(List.of("2", "3", "5", "stop"), args[2]);
        if (args.length == 4 && sub.equals("event")) return List.of("30", "60", "120");
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
