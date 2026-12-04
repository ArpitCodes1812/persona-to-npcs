package dev.livingvillagers.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** JSON for the gossip file (world/livingvillagers/gossip.json) and a trader's own copy. */
public final class GossipCodec {
    public static final int VERSION = 1;

    private GossipCodec() { }

    public static String write(GossipNetwork n) {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonObject known = new JsonObject();
        for (Map.Entry<String, List<Rumor>> e : n.allKnowledge().entrySet()) known.add(e.getKey(), rumors(e.getValue()));
        root.add("known", known);
        JsonObject deeds = new JsonObject();
        for (Map.Entry<UUID, List<GossipNetwork.WorldDeed>> e : n.allDeeds().entrySet()) {
            JsonArray a = new JsonArray();
            for (GossipNetwork.WorldDeed d : e.getValue()) {
                JsonObject o = new JsonObject();
                o.addProperty("deed", d.deed().id());
                o.addProperty("world", d.world());
                o.addProperty("x", d.x());
                o.addProperty("z", d.z());
                o.addProperty("at", d.at());
                a.add(o);
            }
            deeds.add(e.getKey().toString(), a);
        }
        root.add("deeds", deeds);
        return root.toString();
    }

    public static GossipNetwork read(String json) {
        GossipNetwork n = new GossipNetwork();
        if (json == null || json.isBlank()) return n;
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.has("known")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("known").entrySet()) {
                n.put(e.getKey(), readRumors(e.getValue().getAsJsonArray()));
            }
        }
        if (root.has("deeds")) {
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("deeds").entrySet()) {
                List<GossipNetwork.WorldDeed> list = new ArrayList<>();
                for (JsonElement x : e.getValue().getAsJsonArray()) {
                    JsonObject o = x.getAsJsonObject();
                    Deed d = deed(o);
                    if (d == null) continue;
                    list.add(new GossipNetwork.WorldDeed(d, o.get("world").getAsString(),
                            o.get("x").getAsDouble(), o.get("z").getAsDouble(), o.get("at").getAsLong()));
                }
                n.putDeeds(UUID.fromString(e.getKey()), list);
            }
        }
        return n;
    }

    public static JsonArray rumors(List<Rumor> list) {
        JsonArray a = new JsonArray();
        for (Rumor r : list) {
            JsonObject o = new JsonObject();
            o.addProperty("player", r.player().toString());
            o.addProperty("deed", r.deed().id());
            o.addProperty("subject", r.subject());
            o.addProperty("occurredAt", r.occurredAt());
            o.addProperty("strength", Math.round(r.strength() * 100) / 100.0);
            o.addProperty("hops", r.hops());
            o.addProperty("heardAt", r.heardAt());
            a.add(o);
        }
        return a;
    }

    public static List<Rumor> readRumors(JsonArray a) {
        List<Rumor> out = new ArrayList<>();
        for (JsonElement e : a) {
            JsonObject o = e.getAsJsonObject();
            Deed d = deed(o);
            if (d == null) continue; // a deed from a newer version: skip it rather than fail
            out.add(new Rumor(UUID.fromString(o.get("player").getAsString()), d,
                    o.has("subject") ? o.get("subject").getAsString() : "",
                    o.get("occurredAt").getAsLong(), o.get("strength").getAsDouble(),
                    o.get("hops").getAsInt(), o.get("heardAt").getAsLong()));
        }
        return out;
    }

    private static Deed deed(JsonObject o) {
        try {
            return Deed.fromId(o.get("deed").getAsString());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
