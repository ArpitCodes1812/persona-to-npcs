/** Builders shared by the tests and the fixture generator. */
import type { ChatMessage, LlmProvider } from './llm';
import type { EventType, Memory, PlayerInput, ReactInput, Relation, Traits } from './types';
import { hash32 } from './rules';

export const T0 = 1_767_225_600_000; // 2026-01-01T00:00:00Z

export const PROFILES: Record<string, Traits> = {
  timid: { bravery: 0.1, friendliness: 0.7, greed: 0.3, temper: 0.2 },
  brave: { bravery: 0.85, friendliness: 0.5, greed: 0.4, temper: 0.3 },
  hothead: { bravery: 0.7, friendliness: 0.3, greed: 0.5, temper: 0.9 },
  kind: { bravery: 0.5, friendliness: 0.9, greed: 0.2, temper: 0.2 },
  greedy: { bravery: 0.5, friendliness: 0.5, greed: 0.9, temper: 0.5 },
  average: { bravery: 0.5, friendliness: 0.5, greed: 0.5, temper: 0.5 },
};

export const PLAYERS: Record<string, PlayerInput> = {
  newbie: { level: 0, healthPct: 100, armorTier: 0, holdingWeapon: false, reputation: 0, stats: { villagersKilled: 0, villagersHit: 0 } },
  knight: { level: 35, healthPct: 90, armorTier: 4, holdingWeapon: true, heldItem: 'diamond_sword', reputation: 0, stats: { villagersKilled: 0, villagersHit: 0 } },
  killer: { level: 20, healthPct: 70, armorTier: 3, holdingWeapon: true, heldItem: 'iron_axe', reputation: -40, stats: { villagersKilled: 4, villagersHit: 9 } },
  infamous: { level: 12, healthPct: 100, armorTier: 1, holdingWeapon: false, reputation: -70, stats: { villagersKilled: 2, villagersHit: 3 } },
  hero: { level: 25, healthPct: 100, armorTier: 3, holdingWeapon: false, reputation: 55, stats: { villagersKilled: 0, villagersHit: 0 } },
  // Killed villagers where no one saw: the stat alone must change nothing.
  unseen: { level: 0, healthPct: 100, armorTier: 0, holdingWeapon: false, reputation: 0, stats: { villagersKilled: 5, villagersHit: 5 } },
};

export function input(
  traits: Traits,
  player: PlayerInput,
  type: EventType,
  opts: { memory?: Memory | null; relation?: Relation; isChild?: boolean; now?: number; drama?: number; id?: string } = {},
): ReactInput {
  return {
    villager: { id: opts.id ?? 'v-test', traits, isChild: opts.isChild ?? false, profession: 'farmer' },
    player,
    event: { type, ...(opts.relation ? { relation: opts.relation } : {}) },
    memory: opts.memory ?? null,
    rules: { drama: opts.drama ?? 1, memoryHalfLifeHours: 72 },
    now: opts.now ?? T0,
  };
}

/**
 * A fake LLM whose line depends only on the prompt it receives. If anything about the
 * player's identity leaked into the prompt, two otherwise-identical runs would differ.
 */
export class EchoLlm implements LlmProvider {
  name = 'groq' as const;
  prompts: ChatMessage[][] = [];
  constructor(private lines: (string | Error)[] = []) {}
  async model() {
    return 'echo-test';
  }
  async complete(messages: ChatMessage[]) {
    this.prompts.push(messages.map((m) => ({ ...m })));
    const next = this.lines.shift();
    if (next instanceof Error) throw next;
    if (next !== undefined) return JSON.stringify({ line: next });
    const h = hash32(messages.map((m) => m.content).join('|'));
    return JSON.stringify({ line: `Line ${h.toString(16)}.` });
  }
}
