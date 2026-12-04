package dev.livingvillagers.paper;

import dev.livingvillagers.core.FamilyRecord;
import dev.livingvillagers.core.Relation;
import dev.livingvillagers.core.Traits;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** /lv info | family | memory | gossip | rep | stats | check | ping | testapi | save | reload | selftest */
final class LvCommand implements TabExecutor {
    private static final List<String> SUBS = List.of("info", "family", "memory", "gossip", "rep", "stats", "check", "ping", "testapi", "save", "reload", "selftest");
    private final LivingVillagersPlugin p;

    LvCommand(LivingVillagersPlugin p) {
        this.p = p;
    }

    static String shortId(String id) {
        return id == null ? "?" : id.substring(0, Math.min(8, id.length()));
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        String sub = args.length == 0 ? "stats" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "info" -> withTarget(s, r -> info(s, r));
            case "family" -> withTarget(s, r -> family(s, r));
            case "memory" -> withTarget(s, r -> memory(s, r));
            case "gossip" -> withTarget(s, r -> gossip(s, r));
            case "rep" -> withTarget(s, r -> rep(s, r));
            case "ping" -> p.reactions.ping(s);
            case "testapi" -> testApi(s);
            case "stats" -> stats(s);
            case "check" -> check(s);
            case "save" -> {
                p.saveAsync();
                msg(s, "Saving the family registry to " + p.storeFile());
            }
            case "reload" -> {
                p.reloadRules();
                msg(s, "World rules reloaded from config.yml.");
            }
            case "selftest" -> new SelfTest(p, s).run();
            default -> msg(s, "Usage: /lv <" + String.join("|", SUBS) + ">");
        }
        return true;
    }

    private void withTarget(CommandSender s, java.util.function.Consumer<FamilyRecord> then) {
        if (!(s instanceof Player pl)) {
            msg(s, "Look at a villager in-game to use this.");
            return;
        }
        Entity t = pl.getTargetEntity(10);
        if (t == null || !LivingVillagersPlugin.isVillagerLike(t)) {
            msg(s, "Look at a villager (within 10 blocks).");
            return;
        }
        then.accept(p.ensure((LivingEntity) t));
    }

    private void info(CommandSender s, FamilyRecord r) {
        Traits t = r.traits;
        msg(s, "Villager " + shortId(r.id) + " · " + r.state.name().toLowerCase() + " · generation " + r.generation
                + (r.isFounder() ? " (founder)" : ""));
        msg(s, String.format(Locale.ROOT, "Bravery %.2f  Friendliness %.2f  Greed %.2f  Temper %.2f",
                t.bravery(), t.friendliness(), t.greed(), t.temper()));
        msg(s, "Village bell: " + (r.village == null ? "none yet" : r.village)
                + " · neighbours " + p.graph.neighbours(r.id).size());
    }

    private void family(CommandSender s, FamilyRecord r) {
        msg(s, "Family of " + shortId(r.id) + ":");
        msg(s, "  Parents: " + (r.isFounder() ? "none (founder)" : names(r.parents())));
        msg(s, "  Partner: " + (r.partner == null ? "none" : name(r.partner))
                + (r.formerPartners.isEmpty() ? "" : " · former: " + names(r.formerPartners)));
        msg(s, "  Children: " + (r.children.isEmpty() ? "none" : names(r.children)));
        List<String> sib = new ArrayList<>();
        for (FamilyRecord o : p.graph.siblings(r.id)) {
            sib.add(name(o.id) + (p.graph.relation(r.id, o.id) == Relation.HALF_SIBLING ? " (half)" : ""));
        }
        msg(s, "  Siblings: " + (sib.isEmpty() ? "none" : String.join(", ", sib)));
    }

    private String name(String id) {
        FamilyRecord r = p.graph.get(id);
        if (r == null) return shortId(id) + " (unknown)";
        return shortId(id) + switch (r.state) {
            case DEAD -> " (dead)";
            case ZOMBIE -> " (zombie)";
            default -> "";
        };
    }

    private String names(List<String> ids) {
        return ids.stream().map(this::name).collect(Collectors.joining(", "));
    }

    private void stats(CommandSender s) {
        int alive = 0, zombies = 0, dead = 0, bred = 0, partnered = 0, maxGen = 0;
        for (FamilyRecord r : p.graph.all()) {
            switch (r.state) {
                case ALIVE -> alive++;
                case ZOMBIE -> zombies++;
                case DEAD -> dead++;
            }
            if (!r.isFounder()) bred++;
            if (r.partner != null) partnered++;
            maxGen = Math.max(maxGen, r.generation);
        }
        msg(s, "Living Villagers: " + p.graph.size() + " known (" + alive + " alive, " + zombies + " zombie, "
                + dead + " dead), " + bred + " born here, " + partnered / 2 + " couples, deepest generation " + maxGen);
        msg(s, "Since start: " + p.founders + " new founders, " + p.births + " births, " + p.restored
                + " restored, " + p.deaths + " deaths, blocked breedings " + p.blocked);
        msg(s, "Reactions: " + p.reactions.stats());
        msg(s, "Gossip: " + (p.rules.gossipEnabled ? p.gossip.stats() : "off"));
        msg(s, "AI lines: " + (p.rules.aiEnabled ? p.rules.apiUrl : "off (template lines)"));
        msg(s, "Registry: " + p.storeFile());
    }

    private void check(CommandSender s) {
        List<String> problems = p.graph.validate();
        if (problems.isEmpty()) {
            msg(s, "Family registry OK: every link points both ways (" + p.graph.size() + " villagers).");
            return;
        }
        msg(s, problems.size() + " problems:");
        problems.stream().limit(10).forEach(x -> msg(s, "  " + x));
    }

    private void memory(CommandSender s, FamilyRecord r) {
        if (!(s instanceof Player pl)) return;
        org.bukkit.entity.Entity e = org.bukkit.Bukkit.getEntity(r.entity);
        dev.livingvillagers.core.Memory m = e == null ? null : p.reactions.memory.get(e, pl.getUniqueId());
        if (m == null) {
            msg(s, shortId(r.id) + " has no memory of you.");
            return;
        }
        msg(s, shortId(r.id) + " remembers you: trust " + m.trust + ", fear " + m.fear + ", respect " + m.respect
                + ", grudge " + m.grudge + ", " + m.interactions + " encounters");
        msg(s, "  Recent: " + m.events.stream().map(x -> x.type() + "->" + x.reaction()).collect(Collectors.joining(", ")));
    }

    /** Everything this villager knows, about anyone: what it saw and what it heard. */
    private void gossip(CommandSender s, FamilyRecord r) {
        var rules = p.rules.gossip;
        long now = System.currentTimeMillis();
        var known = p.gossip.network.knowledge(r.id);
        if (known.isEmpty()) {
            msg(s, shortId(r.id) + " knows no stories.");
            return;
        }
        msg(s, shortId(r.id) + " knows " + known.size() + " stor" + (known.size() == 1 ? "y" : "ies") + ":");
        known.stream().sorted(java.util.Comparator.comparingDouble(x -> -x.strengthAt(now, rules.halfLifeHours()))).limit(10)
                .forEach(x -> {
                    var who = org.bukkit.Bukkit.getOfflinePlayer(x.player()).getName();
                    msg(s, String.format(Locale.ROOT, "  %s %s %s · %s · strength %.0f · %s ago",
                            who == null ? shortId(x.player().toString()) : who, x.deed().words,
                            x.subject().isEmpty() ? "" : "(" + shortId(x.subject()) + ")",
                            x.saw() ? "saw it" : "heard it, " + x.hops() + " retelling" + (x.hops() == 1 ? "" : "s") + " from a witness",
                            x.strengthAt(now, rules.halfLifeHours()), ago(now - x.occurredAt())));
                });
    }

    /** What this villager, its village and the wider world think of you. */
    private void rep(CommandSender s, FamilyRecord r) {
        if (!(s instanceof Player pl)) return;
        var rules = p.rules.gossip;
        long now = System.currentTimeMillis();
        var n = p.gossip.network;
        var at = pl.getLocation();
        int own = n.opinion(r.id, pl.getUniqueId(), now, rules);
        int village = n.villageOpinion(r.village, pl.getUniqueId(), p.graph, now, rules);
        int world = n.worldReputation(pl.getUniqueId(), at.getWorld().getName(), at.getX(), at.getZ(), now, rules);
        org.bukkit.entity.Entity e = org.bukkit.Bukkit.getEntity(r.entity);
        int acted = e instanceof LivingEntity le ? p.gossip.reputation(r, le, pl.getUniqueId()) : 0;
        msg(s, "Your reputation with " + shortId(r.id) + ": " + acted + " (-100..100)");
        msg(s, "  its own view " + own + " + half its village's " + village + " + a quarter of the world's " + world + " here");
    }

    static String ago(long ms) {
        long m = Math.max(0, ms) / 60_000;
        if (m < 60) return m + "m";
        if (m < 48 * 60) return (m / 60) + "h";
        return (m / 1440) + "d";
    }

    /** Sends a sample reaction (a timid villager is hit) to the API and logs the full answer. */
    private void testApi(CommandSender s) {
        var in = new dev.livingvillagers.core.ReactionRules.Input("selftest-villager",
                new Traits(0.15, 0.7, 0.3, 0.2), false, "farmer",
                new dev.livingvillagers.core.ReactionRules.Player(5, 100, 1, true, "iron_sword", 0, 0, 1),
                "hit", null, null, p.rules.drama, p.rules.memoryHalfLifeHours, System.currentTimeMillis());
        var local = p.reactions.rules.decide(in);
        msg(s, "Local rules: " + local.reaction() + " + " + local.action() + ". Asking " + p.rules.apiUrl + "/api/react ...");
        p.reactions.api.react(p.rules.apiUrl, ApiClient.body(in, p.rules.timeoutSeconds), p.rules.timeoutSeconds).whenComplete((res, err) ->
                org.bukkit.Bukkit.getScheduler().runTask(p, () -> {
                    if (err != null) {
                        msg(s, "testapi FAILED: " + (err.getCause() != null ? err.getCause() : err));
                        return;
                    }
                    String reaction = res.get("reaction").getAsString(), action = res.get("action").getAsString();
                    boolean agree = reaction.equals(local.reaction()) && action.equals(local.action())
                            && res.getAsJsonObject("memory").equals(local.memory().toJson());
                    String text = "API: " + reaction + " + " + action + " [" + res.get("source").getAsString()
                            + (res.get("model").isJsonNull() ? "" : ", " + res.get("model").getAsString()) + "] \"" + res.get("line").getAsString()
                            + "\" | rules agree with plugin: " + agree;
                    msg(s, text);
                    p.getLogger().info(text);
                }));
    }

    static void msg(CommandSender s, String text) {
        s.sendMessage(Component.text(text, NamedTextColor.GOLD));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] args) {
        if (args.length != 1) return List.of();
        return SUBS.stream().filter(x -> x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
