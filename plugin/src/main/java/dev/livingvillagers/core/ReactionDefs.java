package dev.livingvillagers.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** shared/reactions.json (bundled into the jar): template lines and relation words. */
public final class ReactionDefs {
    private final Map<String, List<String>> templates = new HashMap<>();
    private final Map<String, String> relations = new HashMap<>();

    public ReactionDefs(JsonObject root) {
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("reactions").entrySet()) {
            List<String> list = new ArrayList<>();
            for (JsonElement t : e.getValue().getAsJsonObject().getAsJsonArray("templates")) list.add(t.getAsString());
            templates.put(e.getKey(), list);
        }
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("relations").entrySet()) {
            relations.put(e.getKey(), e.getValue().getAsString());
        }
    }

    public static ReactionDefs load() {
        try (InputStream in = ReactionDefs.class.getResourceAsStream("/reactions.json")) {
            if (in == null) throw new IllegalStateException("reactions.json missing from the jar");
            return new ReactionDefs(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public List<String> templates(String reaction) {
        return templates.getOrDefault(reaction, List.of("..."));
    }

    public String relationWord(String relation) {
        return relations.getOrDefault(relation == null ? "sibling" : relation, "my family");
    }
}
