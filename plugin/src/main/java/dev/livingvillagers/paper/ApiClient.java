package dev.livingvillagers.paper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.livingvillagers.core.ReactionRules;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Non-blocking client for the Living Villagers API. Runs on the JDK HTTP client's own threads;
 * callers hop back to the main thread before touching the world.
 */
final class ApiClient {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final String userAgent;

    ApiClient(String version) {
        this.userAgent = "LivingVillagers-Paper/" + version;
    }

    /** The request body: exactly the rules' input. Gameplay data only, no player name or UUID. */
    /** Body with a time budget: the API answers (with a template if it must) before we give up. */
    static JsonObject body(ReactionRules.Input in, int timeoutSeconds) {
        JsonObject o = body(in);
        o.addProperty("budgetMs", Math.max(1000, Math.min(9000, timeoutSeconds * 1000 - 500)));
        return o;
    }

    static JsonObject body(ReactionRules.Input in) {
        JsonObject v = new JsonObject();
        v.addProperty("id", in.villagerId());
        JsonObject t = new JsonObject();
        t.addProperty("bravery", in.traits().bravery());
        t.addProperty("friendliness", in.traits().friendliness());
        t.addProperty("greed", in.traits().greed());
        t.addProperty("temper", in.traits().temper());
        v.add("traits", t);
        v.addProperty("isChild", in.isChild());
        if (in.profession() != null) v.addProperty("profession", in.profession());

        ReactionRules.Player p = in.player();
        JsonObject pl = new JsonObject();
        pl.addProperty("level", p.level());
        pl.addProperty("healthPct", p.healthPct());
        pl.addProperty("armorTier", p.armorTier());
        pl.addProperty("holdingWeapon", p.holdingWeapon());
        if (p.heldItem() != null) pl.addProperty("heldItem", p.heldItem());
        pl.addProperty("reputation", p.reputation());
        JsonObject stats = new JsonObject();
        stats.addProperty("villagersKilled", p.villagersKilled());
        stats.addProperty("villagersHit", p.villagersHit());
        pl.add("stats", stats);

        JsonObject ev = new JsonObject();
        ev.addProperty("type", in.eventType());
        if (in.relation() != null) ev.addProperty("relation", in.relation());

        JsonObject rules = new JsonObject();
        rules.addProperty("drama", in.drama());
        rules.addProperty("memoryHalfLifeHours", in.memoryHalfLifeHours());

        JsonObject o = new JsonObject();
        o.add("villager", v);
        o.add("player", pl);
        o.add("event", ev);
        if (in.memory() != null) o.add("memory", in.memory().toJson());
        o.add("rules", rules);
        o.addProperty("now", in.now());
        return o;
    }

    CompletableFuture<JsonObject> react(String apiUrl, JsonObject body, int timeoutSeconds) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(trim(apiUrl) + "/api/react"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .version(versionFor(apiUrl))
                .header("Content-Type", "application/json")
                .header("User-Agent", userAgent)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
            if (res.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + res.statusCode() + ": " + abbreviate(res.body()));
            JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
            if (!json.has("reaction") || !json.has("line")) throw new IllegalStateException("response missing reaction/line");
            return json;
        });
    }

    CompletableFuture<JsonObject> health(String apiUrl, int timeoutSeconds) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(trim(apiUrl) + "/api/health?check=llm"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .version(versionFor(apiUrl))
                .header("User-Agent", userAgent)
                .GET()
                .build();
        long start = System.nanoTime();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
            if (res.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + res.statusCode());
            JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
            json.addProperty("_ms", (System.nanoTime() - start) / 1_000_000);
            return json;
        });
    }

    /** Plain http (local dev servers) can't take the HTTP/2 upgrade the JDK client attempts. */
    private static HttpClient.Version versionFor(String url) {
        return url.startsWith("https://") ? HttpClient.Version.HTTP_2 : HttpClient.Version.HTTP_1_1;
    }

    private static String trim(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String abbreviate(String s) {
        return s == null ? "" : s.length() > 200 ? s.substring(0, 200) + "..." : s;
    }
}
