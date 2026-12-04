/**
 * The deterministic reaction rules. Mirrored line-for-line in the plugin
 * (plugin/src/main/java/dev/livingvillagers/core/ReactionRules.java); both run the cases in
 * shared/fixtures/react-cases.json so they can't drift apart.
 *
 * Only traits, memory, gameplay stats and the event decide anything. No identity, no LLM.
 */
import reactionsJson from '../../shared/reactions.json';
import type { Action, Decision, EventType, Memory, PlayerInput, ReactInput, ReactionId, Relation, Traits } from './types';

interface ReactionDef {
  tone: string;
  forbidden: string[];
  templates: string[];
}
export const REACTIONS = reactionsJson.reactions as Record<ReactionId, ReactionDef>;
export const RELATION_WORDS = reactionsJson.relations as Record<Relation, string>;

const MAX_EVENTS = 6;

export function emptyMemory(): Memory {
  return { trust: 0, fear: 0, respect: 0, grudge: 0, interactions: 0, lastSeen: 0, events: [] };
}

const clamp = (x: number, lo: number, hi: number) => Math.max(lo, Math.min(hi, x));

/** Feelings fade with time. Grudges fade at half the speed. */
export function fade(m: Memory, now: number, halfLifeHours: number): Memory {
  if (m.lastSeen <= 0 || now <= m.lastSeen || halfLifeHours <= 0) return { ...m, events: [...m.events] };
  const hours = (now - m.lastSeen) / 3600000;
  const f = Math.pow(0.5, hours / halfLifeHours);
  const g = Math.pow(0.5, hours / (halfLifeHours * 2));
  return {
    ...m,
    trust: Math.round(m.trust * f),
    fear: Math.round(m.fear * f),
    respect: Math.round(m.respect * f),
    grudge: Math.round(m.grudge * g),
    events: [...m.events],
  };
}

/** How dangerous the player looks, 0..1, from gameplay facts only. */
export function threatLevel(p: PlayerInput): number {
  const lvl = Math.min(1, p.level / 40) * 0.3;
  const armor = (p.armorTier / 5) * 0.3;
  const weapon = p.holdingWeapon ? 0.25 : 0;
  // Infamy comes only from what villagers saw or heard through gossip (reputation), never from hidden stats.
  const infamy = Math.min(1, Math.max(0, -p.reputation) / 60) * 0.15;
  return clamp(lvl + armor + weapon + infamy, 0, 1);
}

/** Bravery and temper against how scary the player is and how afraid the villager already is. */
export function courage(t: Traits, threat: number, fear: number): number {
  return t.bravery + 0.3 * t.temper - 0.6 * threat - fear / 200;
}

interface Pick {
  reaction: ReactionId;
  action: Action;
  reason: string;
}

function pick(input: ReactInput, m: Memory, threat: number, c: number): Pick {
  const { villager: v, player: p, event } = input;
  const t = v.traits;
  const cs = c.toFixed(2);
  switch (event.type) {
    case 'hit':
      if (v.isChild) return { reaction: 'fearful', action: 'flee', reason: 'a child villager was hit' };
      if (c < 0.25) return { reaction: 'fearful', action: 'flee', reason: `courage ${cs} is low` };
      if (t.temper >= 0.6 && c >= 0.45) return { reaction: 'defiant', action: 'fight_back', reason: `hot-tempered (${t.temper}) and brave enough (courage ${cs})` };
      return { reaction: 'angry', action: 'call_guards', reason: `brave enough to call the golems (courage ${cs})` };
    case 'family_hurt':
      if (v.isChild) return { reaction: 'fearful', action: 'flee', reason: 'a child saw family get hurt' };
      if (c < 0.2) return { reaction: 'fearful', action: 'flee', reason: `courage ${cs} is low` };
      if (event.relation === 'child') {
        return t.temper >= 0.5
          ? { reaction: 'protective', action: 'fight_back', reason: 'a parent defends their child' }
          : { reaction: 'protective', action: 'call_guards', reason: 'a parent calls the golems for their child' };
      }
      return { reaction: 'angry', action: 'call_guards', reason: `family (${event.relation ?? 'relative'}) was hurt` };
    case 'family_killed':
      if (v.isChild) return { reaction: 'grieving', action: 'flee', reason: 'a child lost family' };
      if (c >= 0.5 && t.temper >= 0.6) return { reaction: 'defiant', action: 'call_guards', reason: 'brave and hot-tempered: wants revenge' };
      return { reaction: 'grieving', action: 'refuse_trade', reason: `grieving (${event.relation ?? 'relative'} was killed)` };
    case 'gift':
      if (m.grudge >= 60) return { reaction: 'resentful', action: 'none', reason: `grudge ${m.grudge} is too deep for a gift to fix` };
      return { reaction: 'grateful', action: 'none', reason: 'received a gift' };
    default: {
      // interact / trade
      if (m.fear >= 50 && c < 0.5) return { reaction: 'fearful', action: 'flee', reason: `fear ${m.fear} is high` };
      if (m.grudge >= 40) return { reaction: 'resentful', action: 'refuse_trade', reason: `grudge ${m.grudge}` };
      if (m.trust <= -25) return { reaction: 'suspicious', action: 'refuse_trade', reason: `trust ${m.trust} is low` };
      if (m.interactions === 0) {
        if (p.reputation <= -30) {
          return { reaction: 'suspicious', action: 'none', reason: `first meeting, but has heard bad things (reputation ${p.reputation})` };
        }
        if (threat >= 0.7 && t.bravery < 0.35) return { reaction: 'fearful', action: 'none', reason: `timid villager meets a dangerous-looking stranger (threat ${threat.toFixed(2)})` };
        if (p.reputation >= 40) return { reaction: 'curious', action: 'none', reason: `first meeting, has heard good things (reputation ${p.reputation})` };
        return { reaction: 'stranger', action: 'none', reason: 'first meeting' };
      }
      if (p.reputation <= -50) return { reaction: 'suspicious', action: 'refuse_trade', reason: `reputation ${p.reputation} is bad` };
      const discount = m.trust >= 60 && t.greed < 0.6;
      if (event.type === 'trade') return { reaction: 'trading', action: discount ? 'discount' : 'none', reason: 'completed a trade' };
      if (m.trust >= 50) return { reaction: 'friendly', action: discount ? 'discount' : 'none', reason: `trust ${m.trust} is high` };
      if (m.interactions >= 3) return { reaction: 'recognition', action: 'none', reason: `${m.interactions} earlier meetings` };
      return { reaction: 'curious', action: 'none', reason: 'getting to know the player' };
    }
  }
}

interface Delta {
  trust: number;
  fear: number;
  respect: number;
  grudge: number;
}

function baseDelta(type: EventType, t: Traits, relation: Relation | undefined): Delta {
  const scared = 1.5 - t.bravery;
  switch (type) {
    case 'interact':
      return { trust: 2, fear: -2, respect: 1, grudge: -1 };
    case 'trade':
      return { trust: 4, fear: -1, respect: 2, grudge: -2 };
    case 'gift':
      return { trust: 12 + t.greed * 8, fear: -5, respect: 4, grudge: -8 };
    case 'hit':
      return { trust: -20, fear: 20 * scared, respect: -8, grudge: 15 + t.temper * 15 };
    case 'family_hurt':
      return { trust: -15, fear: 10 * scared, respect: -6, grudge: (20 + t.temper * 20) * (relation === 'child' ? 1.5 : 1) };
    case 'family_killed':
      return { trust: -40, fear: 15 * scared, respect: -20, grudge: 60 };
  }
}

export function applyEvent(m: Memory, input: ReactInput, reaction: ReactionId): Memory {
  const t = input.villager.traits;
  const d = baseDelta(input.event.type, t, input.event.relation);
  const drama = input.rules.drama;
  const trustScale = d.trust > 0 ? 0.6 + t.friendliness * 0.8 : 1.4 - t.friendliness * 0.8;
  const ev = { type: input.event.type, reaction, at: input.now, ...(input.event.relation ? { relation: input.event.relation } : {}) };
  return {
    trust: Math.round(clamp(m.trust + d.trust * trustScale * drama, -100, 100)),
    fear: Math.round(clamp(m.fear + d.fear * drama, 0, 100)),
    respect: Math.round(clamp(m.respect + d.respect * drama, -100, 100)),
    grudge: Math.round(clamp(m.grudge + d.grudge * drama, 0, 100)),
    interactions: m.interactions + 1,
    lastSeen: input.now,
    events: [...m.events, ev].slice(-MAX_EVENTS),
  };
}

/** Same string hash in Java: h = h * 31 + c, as an unsigned 32-bit int. */
export function hash32(s: string): number {
  let h = 0;
  for (let i = 0; i < s.length; i++) h = (Math.imul(h, 31) + s.charCodeAt(i)) >>> 0;
  return h;
}

export function templateLine(reaction: ReactionId, seed: string, relation?: Relation): string {
  const list = REACTIONS[reaction].templates;
  const line = list[hash32(seed) % list.length];
  return line.replaceAll('{relation}', RELATION_WORDS[relation ?? 'sibling'] ?? 'my family');
}

/** Rules decide everything except the wording. */
export function decide(input: ReactInput): Decision {
  const m0 = fade(input.memory ?? emptyMemory(), input.now, input.rules.memoryHalfLifeHours);
  const threat = threatLevel(input.player);
  const c = courage(input.villager.traits, threat, m0.fear);
  const p = pick(input, m0, threat, c);
  const m1 = applyEvent(m0, input, p.reaction);
  let action = p.action;
  const reasons = [p.reason];
  if (p.reaction === 'grateful' && m1.trust >= 60 && input.villager.traits.friendliness >= 0.6) {
    action = 'give_item';
    reasons.push(`trust ${m1.trust} and friendly: gives something back`);
  }
  const seed = `${input.villager.id}:${input.event.type}:${m1.interactions}`;
  return { reaction: p.reaction, action, memory: m1, reasons, templateLine: templateLine(p.reaction, seed, input.event.relation) };
}
