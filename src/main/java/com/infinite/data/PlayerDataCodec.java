package com.infinite.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.infinite.model.Currency;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * JSON (de)serialization for {@link PlayerData}. Decoding is defensive: every field is validated
 * individually and invalid entries are dropped (and reported) instead of failing the whole profile.
 */
public final class PlayerDataCodec {
    private PlayerDataCodec() {}

    public static String encode(PlayerData d) {
        JsonObject o = new JsonObject();
        o.addProperty("v", PlayerData.DATA_VERSION);
        o.addProperty("name", d.name());
        o.addProperty("cash", d.cash().toString());
        o.addProperty("uncollected", d.uncollected().toString());
        o.addProperty("offlinePending", d.offlinePending().toString());
        o.addProperty("offlinePendingSeconds", d.offlinePendingSeconds());
        JsonObject cur = new JsonObject();
        d.currencies().forEach((k, v) -> cur.addProperty(k.name(), v.toString()));
        o.add("currencies", cur);
        o.add("counters", bigMap(d.counters()));
        JsonObject gens = new JsonObject();
        d.generators().forEach(gens::addProperty);
        o.add("generators", gens);
        o.add("cosmic", bigMap(d.cosmicAmounts()));
        JsonObject cb = new JsonObject();
        d.cosmicBoughtMap().forEach(cb::addProperty);
        o.add("cosmicBought", cb);
        JsonObject up = new JsonObject();
        d.upgrades().forEach(up::addProperty);
        o.add("upgrades", up);
        JsonObject set = new JsonObject();
        d.settings().forEach(set::addProperty);
        o.add("settings", set);
        var ach = new com.google.gson.JsonArray();
        d.achievements().forEach(ach::add);
        o.add("achievements", ach);
        o.addProperty("title", d.title());
        o.addProperty("firstJoin", d.firstJoin());
        o.addProperty("lastSeen", d.lastSeen());
        o.addProperty("lastLogout", d.lastLogout());
        o.addProperty("productionAtLogout", d.productionAtLogout().toString());
        o.addProperty("runStart", d.runStart());
        o.addProperty("overclockUntil", d.overclockUntil());
        o.addProperty("overclockReadyAt", d.overclockReadyAt());
        return o.toString();
    }

    private static JsonObject bigMap(Map<String, BigDecimal> m) {
        JsonObject o = new JsonObject();
        m.forEach((k, v) -> o.addProperty(k, v.toString()));
        return o;
    }

    /** Decodes JSON; corrupt or missing fields fall back to defaults. Never returns null. */
    public static PlayerData decode(UUID uuid, String fallbackName, String json, Logger log) {
        PlayerData d = new PlayerData(uuid, fallbackName);
        if (json == null || json.isBlank()) return d;
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) throw new IllegalStateException("root is not an object");
            o = e.getAsJsonObject();
        } catch (Exception ex) {
            warn(log, uuid, "unreadable profile JSON, starting from defaults: " + ex.getMessage());
            return d;
        }
        int version = intOr(o, "v", 0);
        if (version > PlayerData.DATA_VERSION) warn(log, uuid, "profile from newer data version " + version);
        String name = str(o, "name");
        if (name != null && !name.isBlank() && fallbackName == null) d.name(name);
        d.cash(big(o, "cash", log, uuid));
        d.uncollected(big(o, "uncollected", log, uuid));
        d.offlinePending(big(o, "offlinePending", log, uuid), longOr(o, "offlinePendingSeconds", 0));
        JsonObject cur = obj(o, "currencies");
        if (cur != null) for (var en : cur.entrySet()) {
            try {
                Currency c = Currency.valueOf(en.getKey());
                if (c != Currency.CASH) d.setBalance(c, parseBig(en.getValue()));
            } catch (Exception ex) { warn(log, uuid, "dropped invalid currency " + en.getKey()); }
        }
        JsonObject counters = obj(o, "counters");
        if (counters != null) for (var en : counters.entrySet()) {
            try { d.counter(en.getKey(), parseBig(en.getValue())); }
            catch (Exception ex) { warn(log, uuid, "dropped invalid counter " + en.getKey()); }
        }
        JsonObject gens = obj(o, "generators");
        if (gens != null) for (var en : gens.entrySet()) {
            try { d.owned(en.getKey(), Math.max(0, en.getValue().getAsLong())); }
            catch (Exception ex) { warn(log, uuid, "dropped invalid generator " + en.getKey()); }
        }
        JsonObject cosmic = obj(o, "cosmic");
        if (cosmic != null) for (var en : cosmic.entrySet()) {
            try { d.cosmicAmount(en.getKey(), parseBig(en.getValue())); }
            catch (Exception ex) { warn(log, uuid, "dropped invalid cosmic " + en.getKey()); }
        }
        JsonObject cb = obj(o, "cosmicBought");
        if (cb != null) for (var en : cb.entrySet()) {
            try { d.cosmicBought(en.getKey(), Math.max(0, en.getValue().getAsLong())); }
            catch (Exception ex) { warn(log, uuid, "dropped invalid cosmicBought " + en.getKey()); }
        }
        JsonObject up = obj(o, "upgrades");
        if (up != null) for (var en : up.entrySet()) {
            try { d.level(en.getKey(), Math.max(0, en.getValue().getAsInt())); }
            catch (Exception ex) { warn(log, uuid, "dropped invalid upgrade " + en.getKey()); }
        }
        JsonObject set = obj(o, "settings");
        if (set != null) for (var en : set.entrySet()) {
            if (en.getValue().isJsonPrimitive()) d.setting(en.getKey(), en.getValue().getAsString());
        }
        if (o.has("achievements") && o.get("achievements").isJsonArray()) {
            for (JsonElement el : o.getAsJsonArray("achievements")) {
                if (el.isJsonPrimitive()) d.grantAchievement(el.getAsString());
            }
        }
        String title = str(o, "title");
        d.title(title == null ? "" : title);
        d.firstJoin(longOr(o, "firstJoin", 0));
        d.lastSeen(longOr(o, "lastSeen", 0));
        d.lastLogout(longOr(o, "lastLogout", 0));
        d.productionAtLogout(big(o, "productionAtLogout", log, uuid));
        d.runStart(longOr(o, "runStart", 0));
        d.overclockUntil(longOr(o, "overclockUntil", 0));
        d.overclockReadyAt(longOr(o, "overclockReadyAt", 0));
        d.clearDirty();
        return d;
    }

    private static BigDecimal parseBig(JsonElement e) {
        BigDecimal v = new BigDecimal(e.getAsString());
        if (v.signum() < 0) throw new IllegalArgumentException("negative");
        return v;
    }

    private static BigDecimal big(JsonObject o, String k, Logger log, UUID uuid) {
        if (!o.has(k)) return BigDecimal.ZERO;
        try { return parseBig(o.get(k)); }
        catch (Exception ex) { warn(log, uuid, "invalid " + k + ", reset to 0"); return BigDecimal.ZERO; }
    }

    private static JsonObject obj(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    private static int intOr(JsonObject o, String k, int def) {
        try { return o.has(k) ? o.get(k).getAsInt() : def; } catch (Exception e) { return def; }
    }

    private static long longOr(JsonObject o, String k, long def) {
        try { return o.has(k) ? Math.max(0, o.get(k).getAsLong()) : def; } catch (Exception e) { return def; }
    }

    private static void warn(Logger log, UUID uuid, String msg) {
        if (log != null) log.warning("[data " + uuid + "] " + msg);
    }
}
