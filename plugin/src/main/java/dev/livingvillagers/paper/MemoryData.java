package dev.livingvillagers.paper;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.livingvillagers.core.Memory;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;

/**
 * A villager's memories of players, kept in its own PersistentDataContainer as
 * {playerUuid: Memory}. Capped so entity data stays small: when full, the oldest memory
 * without a grudge is forgotten first (villagers remember who wronged them).
 */
final class MemoryData {
    static final int MAX_PLAYERS = 16;
    private final NamespacedKey key;

    MemoryData(Plugin plugin) {
        key = new NamespacedKey(plugin, "memory");
    }

    private JsonObject all(Entity v) {
        String raw = v.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null) return new JsonObject();
        try {
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    Memory get(Entity v, UUID player) {
        JsonObject o = all(v);
        JsonElement e = o.get(player.toString());
        if (e == null || !e.isJsonObject()) return null;
        try {
            return Memory.fromJson(e.getAsJsonObject());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    void put(Entity v, UUID player, Memory m) {
        JsonObject o = all(v);
        o.add(player.toString(), m.toJson());
        while (o.size() > MAX_PLAYERS) o.remove(evict(o, player.toString()));
        v.getPersistentDataContainer().set(key, PersistentDataType.STRING, o.toString());
    }

    /** Copy all memories to a new entity (zombie infection / curing). */
    void copy(Entity from, Entity to) {
        String raw = from.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw != null) to.getPersistentDataContainer().set(key, PersistentDataType.STRING, raw);
    }

    int count(Entity v) {
        return all(v).size();
    }

    private static String evict(JsonObject o, String keep) {
        String oldest = null, oldestAny = null;
        long t = Long.MAX_VALUE, tAny = Long.MAX_VALUE;
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            if (e.getKey().equals(keep)) continue;
            JsonObject m = e.getValue().getAsJsonObject();
            long seen = m.has("lastSeen") ? m.get("lastSeen").getAsLong() : 0;
            int grudge = m.has("grudge") ? m.get("grudge").getAsInt() : 0;
            if (seen < tAny) { tAny = seen; oldestAny = e.getKey(); }
            if (grudge < 40 && seen < t) { t = seen; oldest = e.getKey(); }
        }
        return oldest != null ? oldest : oldestAny;
    }
}
