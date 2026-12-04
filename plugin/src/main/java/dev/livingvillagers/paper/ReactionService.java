package dev.livingvillagers.paper;

import com.google.gson.JsonObject;
import dev.livingvillagers.core.FamilyRecord;
import dev.livingvillagers.core.Memory;
import dev.livingvillagers.core.ReactionDefs;
import dev.livingvillagers.core.ReactionRules;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One reaction, start to finish. The rules decide instantly on the main thread (so the game
 * never waits and works offline); the action and memory apply right away; only the spoken
 * line is optionally written by the API, asynchronously, with the template as fallback.
 */
final class ReactionService {
    private final LivingVillagersPlugin p;
    final ReactionRules rules = new ReactionRules(ReactionDefs.load());
    final ApiClient api;
    final ActionApplier actions;
    final PlayerFacts facts;
    final MemoryData memory;

    private final Map<String, Long> lastLine = new HashMap<>();
    private final Map<String, Long> lastEvent = new HashMap<>();
    private final Deque<Long> aiCalls = new ArrayDeque<>();
    final AtomicInteger aiOk = new AtomicInteger(), aiFailed = new AtomicInteger(), aiSkipped = new AtomicInteger();
    final AtomicInteger reactions = new AtomicInteger(), mismatches = new AtomicInteger();
    private volatile long lastErrorLog;

    ReactionService(LivingVillagersPlugin p) {
        this.p = p;
        this.api = new ApiClient(p.getPluginMeta().getVersion());
        this.actions = new ActionApplier(p);
        this.facts = new PlayerFacts(p);
        this.memory = new MemoryData(p);
    }

    /**
     * Ignore repeats of the same event from the same player at the same villager within
     * {@code seconds}, so spam-clicking can't farm trust.
     */
    boolean throttled(Entity v, Player pl, String type, int seconds) {
        String k = v.getUniqueId() + ":" + pl.getUniqueId() + ":" + type;
        long now = System.currentTimeMillis();
        Long last = lastEvent.get(k);
        if (last != null && now - last < seconds * 1000L) return true;
        lastEvent.put(k, now);
        if (lastEvent.size() > 10_000) lastEvent.clear();
        return false;
    }

    /** Main thread only. Returns the decision (for /lv commands and tests). */
    ReactionRules.Decision react(Player pl, LivingEntity v, String eventType, String relation) {
        FamilyRecord rec = p.ensure(v);
        Memory before = memory.get(v, pl.getUniqueId());
        boolean isChild = v instanceof Villager vv ? !vv.isAdult() : v instanceof ZombieVillager z && !z.isAdult();
        String profession = v instanceof Villager vv ? vv.getProfession().getKey().getKey() : "none";
        int reputation = p.gossip.reputation(rec, v, pl.getUniqueId());
        ReactionRules.Input in = new ReactionRules.Input(rec.id, rec.traits, isChild, profession,
                facts.build(pl, reputation), eventType, relation, before, p.rules.drama, p.rules.memoryHalfLifeHours,
                System.currentTimeMillis());
        ReactionRules.Decision d = rules.decide(in);
        memory.put(v, pl.getUniqueId(), d.memory());
        String did = v instanceof Villager ? actions.apply(d.action(), pl, v) : "none (zombie)";
        reactions.incrementAndGet();
        if (p.rules.debug) {
            p.getLogger().info(LvCommand.shortId(rec.id) + " <- " + eventType + (relation != null ? "(" + relation + ")" : "")
                    + ": " + d.reaction() + " + " + did + " | " + String.join("; ", d.reasons()));
        }
        if (v instanceof Villager) speak(pl, v, in, d, p.gossip.about(rec, pl.getUniqueId()));
        return d;
    }

    private void speak(Player pl, LivingEntity v, ReactionRules.Input in, ReactionRules.Decision d,
                       java.util.List<dev.livingvillagers.core.Rumor> knowledge) {
        String key = v.getUniqueId() + ":" + pl.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = lastLine.get(key);
        if (last != null && now - last < p.rules.cooldownSeconds * 1000L) return;
        lastLine.put(key, now);
        if (lastLine.size() > 10_000) lastLine.clear();

        if (!p.rules.aiEnabled || !takeAiSlot()) {
            if (p.rules.aiEnabled) aiSkipped.incrementAndGet();
            say(pl, v, d.templateLine(), "template");
            return;
        }
        UUID pid = pl.getUniqueId(), vid = v.getUniqueId();
        JsonObject body = ApiClient.body(in, p.rules.timeoutSeconds);
        if (!knowledge.isEmpty()) body.getAsJsonObject("player").add("knowledge", GossipService.knowledgeJson(knowledge));
        api.react(p.rules.apiUrl, body, p.rules.timeoutSeconds).whenComplete((res, err) -> {
            if (!p.isEnabled()) return;
            String line = d.templateLine();
            String source = "template";
            if (err != null) {
                aiFailed.incrementAndGet();
                logApiError(err);
            } else {
                aiOk.incrementAndGet();
                String apiReaction = res.get("reaction").getAsString();
                String apiLine = res.get("line").getAsString().trim();
                if (!apiReaction.equals(d.reaction())) {
                    // Version skew between plugin and API: trust our own rules and template.
                    mismatches.incrementAndGet();
                    if (p.rules.debug) p.getLogger().info("API chose " + apiReaction + ", plugin chose " + d.reaction() + "; using the plugin's");
                } else if (!apiLine.isEmpty() && apiLine.length() <= 220) {
                    line = apiLine;
                    source = res.has("source") ? res.get("source").getAsString() : "api";
                }
            }
            String finalLine = line, finalSource = source;
            Bukkit.getScheduler().runTask(p, () -> {
                Player player = Bukkit.getPlayer(pid);
                Entity e = Bukkit.getEntity(vid);
                if (player != null && e instanceof LivingEntity le && le.isValid()) say(player, le, finalLine, finalSource);
            });
        });
    }

    /** The player's name is filled in here, on the server; it never goes to the API. */
    private void say(Player pl, LivingEntity v, String line, String source) {
        String text = line.replace("{player}", pl.getName());
        Component msg = Component.text("<" + speakerName(v) + "> ", NamedTextColor.GREEN)
                .append(Component.text(text, NamedTextColor.WHITE));
        double r2 = p.rules.hearingRadius * p.rules.hearingRadius;
        for (Player near : v.getWorld().getPlayers()) {
            if (near.getLocation().distanceSquared(v.getLocation()) <= r2) near.sendMessage(msg);
        }
        if (p.rules.debug) p.getLogger().info("[" + source + "] " + speakerName(v) + ": " + line);
    }

    static String speakerName(LivingEntity v) {
        if (v instanceof Villager vv) {
            if (!vv.isAdult()) return "Child";
            String prof = vv.getProfession().getKey().getKey();
            if (prof.equals("none") || prof.equals("nitwit")) return "Villager";
            return prof.substring(0, 1).toUpperCase(Locale.ROOT) + prof.substring(1);
        }
        return "Villager";
    }

    private synchronized boolean takeAiSlot() {
        long now = System.currentTimeMillis();
        while (!aiCalls.isEmpty() && now - aiCalls.peekFirst() > 60_000) aiCalls.removeFirst();
        if (aiCalls.size() >= p.rules.maxAiCallsPerMinute) return false;
        aiCalls.addLast(now);
        return true;
    }

    private void logApiError(Throwable err) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLog > 60_000) {
            lastErrorLog = now;
            Throwable cause = err.getCause() != null ? err.getCause() : err;
            p.getLogger().warning("API unavailable (" + cause + "); villagers use template lines. Further errors muted for 60s.");
        }
    }

    /** /lv ping: GET /api/health, reported to the sender. */
    void ping(org.bukkit.command.CommandSender s) {
        String url = p.rules.apiUrl;
        LvCommand.msg(s, "Pinging " + url + "/api/health ...");
        api.health(url, Math.max(12, p.rules.timeoutSeconds)).whenComplete((res, err) -> Bukkit.getScheduler().runTask(p, () -> {
            if (err != null) {
                Throwable c = err.getCause() != null ? err.getCause() : err;
                LvCommand.msg(s, "Ping FAILED: " + c);
                p.getLogger().warning("Ping " + url + " failed: " + c);
                return;
            }
            JsonObject llm = res.has("llm") ? res.getAsJsonObject("llm") : new JsonObject();
            String provider = llm.has("provider") ? llm.get("provider").getAsString() : "?";
            String model = llm.has("model") && !llm.get("model").isJsonNull() ? llm.get("model").getAsString() : "none (template lines)";
            String text = "Ping OK in " + res.get("_ms").getAsLong() + " ms: " + res.get("service").getAsString()
                    + " v" + res.get("version").getAsString() + ", LLM " + provider + " / " + model;
            LvCommand.msg(s, text);
            p.getLogger().info(text);
            if (res.has("llmCheck")) {
                JsonObject c = res.getAsJsonObject("llmCheck");
                String check = c.get("ok").getAsBoolean()
                        ? "AI check OK in " + c.get("ms").getAsLong() + " ms: \"" + c.get("line").getAsString() + "\""
                        : "AI check failed" + (c.has("ms") ? " after " + c.get("ms").getAsLong() + " ms" : "") + ": "
                          + c.get("error").getAsString() + " (villagers will use template lines)";
                LvCommand.msg(s, check);
                p.getLogger().info(check);
            }
        }));
    }

    String stats() {
        return reactions.get() + " reactions; AI lines ok " + aiOk.get() + ", failed " + aiFailed.get()
                + ", rate-limited " + aiSkipped.get() + ", rule mismatches " + mismatches.get();
    }
}
