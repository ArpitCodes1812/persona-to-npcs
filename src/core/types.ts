/**
 * The contract between the plugin and the API. Only gameplay data: there is no field for a
 * player's name, skin, locale, IP or any real-world identity, and unknown fields are stripped.
 */

export const EVENT_TYPES = ['interact', 'trade', 'gift', 'hit', 'family_hurt', 'family_killed'] as const;
export type EventType = (typeof EVENT_TYPES)[number];

export const RELATIONS = ['child', 'parent', 'partner', 'sibling'] as const;
export type Relation = (typeof RELATIONS)[number];

export const REACTION_IDS = [
  'stranger', 'friendly', 'recognition', 'curious', 'trading', 'grateful', 'suspicious',
  'fearful', 'angry', 'defiant', 'protective', 'grieving', 'resentful',
] as const;
export type ReactionId = (typeof REACTION_IDS)[number];

export const ACTIONS = ['none', 'flee', 'refuse_trade', 'discount', 'call_guards', 'fight_back', 'give_item'] as const;
export type Action = (typeof ACTIONS)[number];

/** Each 0..1. Random (seeded by the villager's UUID) or inherited; never a real-world group. */
export interface Traits {
  bravery: number;
  friendliness: number;
  greed: number;
  temper: number;
}

export interface VillagerInput {
  /** Stable villager id (opaque). */
  id: string;
  traits: Traits;
  isChild: boolean;
  /** Minecraft profession key, e.g. "farmer". Flavour for the line only. */
  profession?: string;
}

/** Things a player can be seen doing; mirrors plugin core/Deed.java. */
export const DEEDS = ['killed_villager', 'hurt_child', 'hurt_villager', 'cured_villager', 'defended_village', 'gift'] as const;
export type DeedId = (typeof DEEDS)[number];

/** Something this villager saw itself or heard through gossip (hops = retellings from the witness). */
export interface Knowledge {
  deed: DeedId;
  how: 'saw' | 'heard';
  hops: number;
}

export interface PlayerInput {
  level: number;
  healthPct: number;
  /** 0 (none) .. 5 (netherite) */
  armorTier: number;
  holdingWeapon: boolean;
  heldItem?: string;
  /** Reputation with this villager, -100..100. */
  reputation: number;
  stats: { villagersKilled: number; villagersHit: number };
  /** What this villager saw or heard about the player: the only deeds its line may mention. */
  knowledge?: Knowledge[];
}

export interface GameEvent {
  type: EventType;
  /** For family_hurt / family_killed: who the victim is to this villager. */
  relation?: Relation;
}

export interface MemoryEvent {
  type: EventType;
  reaction: ReactionId;
  at: number;
  relation?: Relation;
}

/** One villager's memory of one player. */
export interface Memory {
  /** -100..100 */
  trust: number;
  /** 0..100 */
  fear: number;
  /** -100..100 */
  respect: number;
  /** 0..100: how much this villager holds against the player */
  grudge: number;
  interactions: number;
  /** ms since epoch; 0 = never */
  lastSeen: number;
  events: MemoryEvent[];
}

export interface WorldRules {
  /** Multiplies every memory change. 1 = normal, 2 = very dramatic, 0.5 = calm. */
  drama: number;
  /** Feelings halve every this many hours (grudges take twice as long). */
  memoryHalfLifeHours: number;
}

export interface ReactInput {
  villager: VillagerInput;
  player: PlayerInput;
  event: GameEvent;
  memory: Memory | null;
  rules: WorldRules;
  /** ms since epoch, sent by the server so results are reproducible. */
  now: number;
}

export interface Decision {
  reaction: ReactionId;
  action: Action;
  memory: Memory;
  reasons: string[];
  /** The safe template line (with {player} left for the server to fill). */
  templateLine: string;
}

export interface TraceStep {
  step: 'guardrail' | 'select' | 'memory' | 'generate' | 'validate' | 'retry' | 'fallback';
  detail: string;
}

export interface ReactResponse {
  reaction: ReactionId;
  action: Action;
  line: string;
  source: 'llm' | 'template';
  model: string | null;
  memory: Memory;
  trace: TraceStep[];
}
