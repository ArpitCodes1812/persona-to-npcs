package dev.livingvillagers.paper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.livingvillagers.core.FamilyCodec;
import dev.livingvillagers.core.FamilyRecord;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Each villager carries its own record in its PersistentDataContainer, so its traits and
 * family links survive restarts and go wherever the entity goes. The world registry
 * ({@link FamilyStore}) is the index across villagers; this is the per-villager copy.
 */
final class VillagerData {
    private final NamespacedKey idKey;
    private final NamespacedKey recordKey;

    VillagerData(Plugin plugin) {
        idKey = new NamespacedKey(plugin, "id");
        recordKey = new NamespacedKey(plugin, "record");
    }

    String id(Entity e) {
        return e.getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    FamilyRecord read(Entity e) {
        String json = e.getPersistentDataContainer().get(recordKey, PersistentDataType.STRING);
        if (json == null) return null;
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            return FamilyCodec.fromJson(o);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    void write(Entity e, FamilyRecord r) {
        PersistentDataContainer pdc = e.getPersistentDataContainer();
        pdc.set(idKey, PersistentDataType.STRING, r.id);
        pdc.set(recordKey, PersistentDataType.STRING, FamilyCodec.toJson(r).toString());
    }
}
