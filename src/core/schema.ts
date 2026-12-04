import { z } from 'zod';
import { DEEDS, EVENT_TYPES, REACTION_IDS, RELATIONS } from './types';

const unit = z.number().finite().min(0).max(1);
const int = (lo: number, hi: number) => z.number().finite().min(lo).max(hi);

/**
 * z.object strips unknown keys, so anything identity-bearing a client might send
 * (name, skin, locale, profile...) is dropped before the engine ever sees it.
 */
export const reactInputSchema = z.object({
  villager: z.object({
    id: z.string().min(1).max(64),
    traits: z.object({ bravery: unit, friendliness: unit, greed: unit, temper: unit }),
    isChild: z.boolean().default(false),
    profession: z.string().max(32).regex(/^[a-z_]*$/).optional(),
  }),
  player: z.object({
    level: int(0, 100000),
    healthPct: int(0, 100),
    armorTier: int(0, 5),
    holdingWeapon: z.boolean().default(false),
    heldItem: z.string().max(48).regex(/^[a-z0-9_]*$/).optional(),
    reputation: int(-100, 100).default(0),
    stats: z.object({
      villagersKilled: int(0, 1e9).default(0),
      villagersHit: int(0, 1e9).default(0),
    }),
    knowledge: z
      .array(z.object({ deed: z.enum(DEEDS), how: z.enum(['saw', 'heard']), hops: int(0, 10) }))
      .max(5)
      .optional(),
  }),
  event: z.object({
    type: z.enum(EVENT_TYPES),
    relation: z.enum(RELATIONS).optional(),
  }),
  memory: z
    .object({
      trust: int(-100, 100),
      fear: int(0, 100),
      respect: int(-100, 100),
      grudge: int(0, 100),
      interactions: int(0, 1e9),
      lastSeen: z.number().finite().min(0),
      events: z
        .array(
          z.object({
            type: z.enum(EVENT_TYPES),
            reaction: z.enum(REACTION_IDS),
            at: z.number().finite(),
            relation: z.enum(RELATIONS).optional(),
          }),
        )
        .max(20),
    })
    .nullable()
    .default(null),
  rules: z
    .object({
      drama: z.number().finite().min(0).max(3).default(1),
      memoryHalfLifeHours: z.number().finite().min(0).max(100000).default(72),
    })
    .default({ drama: 1, memoryHalfLifeHours: 72 }),
  now: z.number().finite().min(0).optional(),
  /** How long the caller will wait for the line, in ms. The API answers within it (template if needed). */
  budgetMs: z.number().int().min(1000).max(9000).optional(),
});
