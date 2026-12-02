package dev.livingvillagers.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** One villager's memory of one player. Same JSON shape as the API's Memory type. */
public final class Memory {
    public record Event(String type, String reaction, long at, String relation) { }

    public int trust;     // -100..100
    public int fear;      // 0..100
    public int respect;   // -100..100
    public int grudge;    // 0..100
    public int interactions;
    public long lastSeen;
    public final List<Event> events = new ArrayList<>();

    public Memory copy() {
        Memory m = new Memory();
        m.trust = trust;
        m.fear = fear;
        m.respect = respect;
        m.grudge = grudge;
        m.interactions = interactions;
        m.lastSeen = lastSeen;
        m.events.addAll(events);
        return m;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("trust", trust);
        o.addProperty("fear", fear);
        o.addProperty("respect", respect);
        o.addProperty("grudge", grudge);
        o.addProperty("interactions", interactions);
        o.addProperty("lastSeen", lastSeen);
        JsonArray arr = new JsonArray();
        for (Event e : events) {
            JsonObject j = new JsonObject();
            j.addProperty("type", e.type());
            j.addProperty("reaction", e.reaction());
            j.addProperty("at", e.at());
            if (e.relation() != null) j.addProperty("relation", e.relation());
            arr.add(j);
        }
        o.add("events", arr);
        return o;
    }

    public static Memory fromJson(JsonObject o) {
        Memory m = new Memory();
        m.trust = o.get("trust").getAsInt();
        m.fear = o.get("fear").getAsInt();
        m.respect = o.get("respect").getAsInt();
        m.grudge = o.get("grudge").getAsInt();
        m.interactions = o.get("interactions").getAsInt();
        m.lastSeen = o.get("lastSeen").getAsLong();
        if (o.has("events")) {
            for (JsonElement el : o.getAsJsonArray("events")) {
                JsonObject e = el.getAsJsonObject();
                m.events.add(new Event(e.get("type").getAsString(), e.get("reaction").getAsString(),
                        e.get("at").getAsLong(), e.has("relation") ? e.get("relation").getAsString() : null));
            }
        }
        return m;
    }
}
