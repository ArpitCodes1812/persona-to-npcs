package dev.livingvillagers.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;
import java.util.UUID;

/** JSON for the family registry file and for a single villager's own copy of its record. */
public final class FamilyCodec {
    public static final int VERSION = 1;

    private FamilyCodec() { }

    public static String write(FamilyGraph g) {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray arr = new JsonArray();
        for (FamilyRecord r : g.all()) arr.add(toJson(r));
        root.add("villagers", arr);
        return root.toString();
    }

    public static FamilyGraph read(String json) {
        FamilyGraph g = new FamilyGraph();
        if (json == null || json.isBlank()) return g;
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        for (JsonElement e : root.getAsJsonArray("villagers")) g.adopt(fromJson(e.getAsJsonObject()));
        return g;
    }

    public static JsonObject toJson(FamilyRecord r) {
        JsonObject o = new JsonObject();
        o.addProperty("id", r.id);
        o.addProperty("entity", r.entity.toString());
        JsonArray t = new JsonArray();
        for (double d : r.traits.asArray()) t.add(d);
        o.add("traits", t);
        if (r.parentA != null) o.addProperty("parentA", r.parentA);
        if (r.parentB != null) o.addProperty("parentB", r.parentB);
        if (r.partner != null) o.addProperty("partner", r.partner);
        o.add("formerPartners", strings(r.formerPartners));
        o.add("children", strings(r.children));
        o.addProperty("generation", r.generation);
        o.addProperty("state", r.state.name());
        o.addProperty("bornAt", r.bornAt);
        if (r.diedAt != 0) o.addProperty("diedAt", r.diedAt);
        if (r.deathCause != null) o.addProperty("deathCause", r.deathCause);
        if (r.killedBy != null) o.addProperty("killedBy", r.killedBy.toString());
        if (r.village != null) o.addProperty("village", r.village);
        return o;
    }

    public static FamilyRecord fromJson(JsonObject o) {
        JsonArray t = o.getAsJsonArray("traits");
        double[] arr = new double[4];
        for (int i = 0; i < 4; i++) arr[i] = t.get(i).getAsDouble();
        FamilyRecord r = new FamilyRecord(o.get("id").getAsString(),
                UUID.fromString(o.get("entity").getAsString()), Traits.fromArray(arr));
        r.parentA = str(o, "parentA");
        r.parentB = str(o, "parentB");
        r.partner = str(o, "partner");
        readStrings(o, "formerPartners", r.formerPartners);
        readStrings(o, "children", r.children);
        r.generation = o.has("generation") ? o.get("generation").getAsInt() : 0;
        r.state = o.has("state") ? FamilyRecord.State.valueOf(o.get("state").getAsString()) : FamilyRecord.State.ALIVE;
        r.bornAt = o.has("bornAt") ? o.get("bornAt").getAsLong() : 0;
        r.diedAt = o.has("diedAt") ? o.get("diedAt").getAsLong() : 0;
        r.deathCause = str(o, "deathCause");
        String k = str(o, "killedBy");
        r.killedBy = k == null ? null : UUID.fromString(k);
        r.village = str(o, "village");
        return r;
    }

    private static JsonArray strings(List<String> list) {
        JsonArray a = new JsonArray();
        list.forEach(a::add);
        return a;
    }

    private static void readStrings(JsonObject o, String key, List<String> into) {
        if (!o.has(key)) return;
        for (JsonElement e : o.getAsJsonArray(key)) into.add(e.getAsString());
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }
}
