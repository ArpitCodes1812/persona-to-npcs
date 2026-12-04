package dev.livingvillagers.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The deterministic reaction rules: a line-for-line mirror of src/core/rules.ts. Both run
 * shared/fixtures/react-cases.json in their tests, so the plugin (which acts instantly and
 * offline) and the API (which writes the line) always agree.
 *
 * Only traits, memory, gameplay stats and the event decide anything. No identity, no LLM.
 */
public final class ReactionRules {
    public static final int MAX_EVENTS = 6;

    public record Player(int level, int healthPct, int armorTier, boolean holdingWeapon, String heldItem,
                         int reputation, int villagersKilled, int villagersHit) { }

    public record Input(String villagerId, Traits traits, boolean isChild, String profession, Player player,
                        String eventType, String relation, Memory memory, double drama,
                        double memoryHalfLifeHours, long now) { }

    public record Decision(String reaction, String action, Memory memory, List<String> reasons, String templateLine) { }

    private final ReactionDefs defs;

    public ReactionRules(ReactionDefs defs) {
        this.defs = defs;
    }

    static double clamp(double x, double lo, double hi) {
        return Math.max(lo, Math.min(hi, x));
    }

    /** JavaScript's Math.round: floor(x + 0.5). */
    static int jsRound(double x) {
        return (int) Math.floor(x + 0.5);
    }

    public static Memory fade(Memory m, long now, double halfLifeHours) {
        Memory out = m.copy();
        if (m.lastSeen <= 0 || now <= m.lastSeen || halfLifeHours <= 0) return out;
        double hours = (now - m.lastSeen) / 3600000.0;
        double f = Math.pow(0.5, hours / halfLifeHours);
        double g = Math.pow(0.5, hours / (halfLifeHours * 2));
        out.trust = jsRound(m.trust * f);
        out.fear = jsRound(m.fear * f);
        out.respect = jsRound(m.respect * f);
        out.grudge = jsRound(m.grudge * g);
        return out;
    }

    public static double threatLevel(Player p) {
        double lvl = Math.min(1, p.level() / 40.0) * 0.3;
        double armor = (p.armorTier() / 5.0) * 0.3;
        double weapon = p.holdingWeapon() ? 0.25 : 0;
        // Infamy comes only from what villagers saw or heard through gossip (reputation), never from hidden stats.
        double infamy = Math.min(1, Math.max(0, -p.reputation()) / 60.0) * 0.15;
        return clamp(lvl + armor + weapon + infamy, 0, 1);
    }

    public static double courage(Traits t, double threat, double fear) {
        return t.bravery() + 0.3 * t.temper() - 0.6 * threat - fear / 200;
    }

    private record Pick(String reaction, String action, String reason) { }

    private static Pick pick(Input in, Memory m, double threat, double c) {
        Traits t = in.traits();
        String cs = String.format(Locale.ROOT, "%.2f", c);
        switch (in.eventType()) {
            case "hit" -> {
                if (in.isChild()) return new Pick("fearful", "flee", "a child villager was hit");
                if (c < 0.25) return new Pick("fearful", "flee", "courage " + cs + " is low");
                if (t.temper() >= 0.6 && c >= 0.45) return new Pick("defiant", "fight_back", "hot-tempered and brave enough");
                return new Pick("angry", "call_guards", "brave enough to call the golems (courage " + cs + ")");
            }
            case "family_hurt" -> {
                if (in.isChild()) return new Pick("fearful", "flee", "a child saw family get hurt");
                if (c < 0.2) return new Pick("fearful", "flee", "courage " + cs + " is low");
                if ("child".equals(in.relation())) {
                    return t.temper() >= 0.5
                            ? new Pick("protective", "fight_back", "a parent defends their child")
                            : new Pick("protective", "call_guards", "a parent calls the golems for their child");
                }
                return new Pick("angry", "call_guards", "family was hurt");
            }
            case "family_killed" -> {
                if (in.isChild()) return new Pick("grieving", "flee", "a child lost family");
                if (c >= 0.5 && t.temper() >= 0.6) return new Pick("defiant", "call_guards", "brave and hot-tempered: wants revenge");
                return new Pick("grieving", "refuse_trade", "grieving");
            }
            case "gift" -> {
                if (m.grudge >= 60) return new Pick("resentful", "none", "grudge " + m.grudge + " is too deep for a gift to fix");
                return new Pick("grateful", "none", "received a gift");
            }
            default -> {
                if (m.fear >= 50 && c < 0.5) return new Pick("fearful", "flee", "fear " + m.fear + " is high");
                if (m.grudge >= 40) return new Pick("resentful", "refuse_trade", "grudge " + m.grudge);
                if (m.trust <= -25) return new Pick("suspicious", "refuse_trade", "trust " + m.trust + " is low");
                if (m.interactions == 0) {
                    if (in.player().reputation() <= -30) {
                        return new Pick("suspicious", "none", "first meeting, but has heard bad things (reputation " + in.player().reputation() + ")");
                    }
                    if (threat >= 0.7 && t.bravery() < 0.35) return new Pick("fearful", "none", "timid villager meets a dangerous-looking stranger");
                    if (in.player().reputation() >= 40) return new Pick("curious", "none", "first meeting, has heard good things (reputation " + in.player().reputation() + ")");
                    return new Pick("stranger", "none", "first meeting");
                }
                if (in.player().reputation() <= -50) return new Pick("suspicious", "refuse_trade", "reputation " + in.player().reputation() + " is bad");
                boolean discount = m.trust >= 60 && t.greed() < 0.6;
                if ("trade".equals(in.eventType())) return new Pick("trading", discount ? "discount" : "none", "completed a trade");
                if (m.trust >= 50) return new Pick("friendly", discount ? "discount" : "none", "trust " + m.trust + " is high");
                if (m.interactions >= 3) return new Pick("recognition", "none", m.interactions + " earlier meetings");
                return new Pick("curious", "none", "getting to know the player");
            }
        }
    }

    private record Delta(double trust, double fear, double respect, double grudge) { }

    private static Delta baseDelta(String type, Traits t, String relation) {
        double scared = 1.5 - t.bravery();
        return switch (type) {
            case "interact" -> new Delta(2, -2, 1, -1);
            case "trade" -> new Delta(4, -1, 2, -2);
            case "gift" -> new Delta(12 + t.greed() * 8, -5, 4, -8);
            case "hit" -> new Delta(-20, 20 * scared, -8, 15 + t.temper() * 15);
            case "family_hurt" -> new Delta(-15, 10 * scared, -6, (20 + t.temper() * 20) * ("child".equals(relation) ? 1.5 : 1));
            case "family_killed" -> new Delta(-40, 15 * scared, -20, 60);
            default -> throw new IllegalArgumentException("unknown event " + type);
        };
    }

    public static Memory applyEvent(Memory m, Input in, String reaction) {
        Traits t = in.traits();
        Delta d = baseDelta(in.eventType(), t, in.relation());
        double drama = in.drama();
        double trustScale = d.trust() > 0 ? 0.6 + t.friendliness() * 0.8 : 1.4 - t.friendliness() * 0.8;
        Memory out = new Memory();
        out.trust = jsRound(clamp(m.trust + d.trust() * trustScale * drama, -100, 100));
        out.fear = jsRound(clamp(m.fear + d.fear() * drama, 0, 100));
        out.respect = jsRound(clamp(m.respect + d.respect() * drama, -100, 100));
        out.grudge = jsRound(clamp(m.grudge + d.grudge() * drama, 0, 100));
        out.interactions = m.interactions + 1;
        out.lastSeen = in.now();
        List<Memory.Event> ev = new ArrayList<>(m.events);
        ev.add(new Memory.Event(in.eventType(), reaction, in.now(), in.relation()));
        int from = Math.max(0, ev.size() - MAX_EVENTS);
        out.events.addAll(ev.subList(from, ev.size()));
        return out;
    }

    /** Same as the TypeScript hash32: h = h * 31 + c over UTF-16 units, unsigned 32-bit. */
    public static long hash32(String s) {
        int h = 0;
        for (int i = 0; i < s.length(); i++) h = h * 31 + s.charAt(i);
        return Integer.toUnsignedLong(h);
    }

    public String templateLine(String reaction, String seed, String relation) {
        List<String> list = defs.templates(reaction);
        String line = list.get((int) (hash32(seed) % list.size()));
        return line.replace("{relation}", defs.relationWord(relation));
    }

    public Decision decide(Input in) {
        Memory m0 = fade(in.memory() == null ? new Memory() : in.memory(), in.now(), in.memoryHalfLifeHours());
        double threat = threatLevel(in.player());
        double c = courage(in.traits(), threat, m0.fear);
        Pick p = pick(in, m0, threat, c);
        Memory m1 = applyEvent(m0, in, p.reaction());
        String action = p.action();
        List<String> reasons = new ArrayList<>(List.of(p.reason()));
        if ("grateful".equals(p.reaction()) && m1.trust >= 60 && in.traits().friendliness() >= 0.6) {
            action = "give_item";
            reasons.add("trust " + m1.trust + " and friendly: gives something back");
        }
        String seed = in.villagerId() + ":" + in.eventType() + ":" + m1.interactions;
        return new Decision(p.reaction(), action, m1, reasons, templateLine(p.reaction(), seed, in.relation()));
    }
}
