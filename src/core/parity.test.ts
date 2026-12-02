import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import { decide } from './rules';
import { input, PLAYERS, PROFILES, T0 } from './testkit';
import type { EventType, Memory, ReactInput, Relation } from './types';
import { EVENT_TYPES } from './types';

/**
 * shared/fixtures/react-cases.json holds inputs and the expected decision. The plugin's JUnit
 * suite (ReactionParityTest) runs the same file through the Java rules, so the two engines
 * must agree exactly. Regenerate after an intentional rules change with:
 *   UPDATE_FIXTURES=1 npx vitest run src/core/parity.test.ts
 */
const FILE = path.resolve(import.meta.dirname, '../../shared/fixtures/react-cases.json');

function buildCases(): { name: string; input: ReactInput }[] {
  const cases: { name: string; input: ReactInput }[] = [];
  const relations: (Relation | undefined)[] = [undefined, 'child', 'partner'];
  for (const [pn, traits] of Object.entries(PROFILES)) {
    for (const [pl, player] of Object.entries(PLAYERS)) {
      for (const type of EVENT_TYPES) {
        for (const rel of type.startsWith('family') ? relations.slice(1) : [undefined]) {
          for (const isChild of [false, true]) {
            cases.push({ name: `${pn}/${pl}/${type}${rel ? `:${rel}` : ''}${isChild ? '/child' : ''}`, input: input(traits, player, type, { relation: rel, isChild, id: `v-${pn}` }) });
          }
        }
      }
    }
  }
  // Scripts that carry memory forward through fading time and changing drama.
  const scripts: [string, EventType[]][] = [
    ['friendship', ['interact', 'gift', 'trade', 'gift', 'gift', 'interact', 'trade', 'interact']],
    ['feud', ['interact', 'hit', 'interact', 'hit', 'family_hurt', 'interact', 'gift', 'interact']],
    ['tragedy', ['trade', 'trade', 'family_killed', 'interact', 'gift', 'interact', 'interact', 'trade']],
    ['devotion', ['gift', 'gift', 'gift', 'gift', 'gift', 'gift', 'gift', 'interact', 'trade', 'interact']],
  ];
  for (const [name, events] of scripts) {
    for (const [pn, traits] of Object.entries(PROFILES)) {
      let memory: Memory | null = null;
      events.forEach((type, i) => {
        const inp = input(traits, PLAYERS.knight, type, {
          memory,
          relation: type.startsWith('family') ? 'child' : undefined,
          now: T0 + i * 7 * 3600_000 + i * i * 1234567,
          drama: [1, 0.5, 2, 1.3][i % 4],
          id: `s-${name}-${pn}`,
        });
        cases.push({ name: `${name}/${pn}/${i}`, input: inp });
        memory = decide(inp).memory;
      });
    }
  }
  return cases;
}

describe('rules parity fixtures', () => {
  const cases = buildCases().map((c) => {
    const d = decide(c.input);
    return { ...c, expected: { reaction: d.reaction, action: d.action, memory: d.memory, templateLine: d.templateLine } };
  });

  if (process.env.UPDATE_FIXTURES) {
    fs.mkdirSync(path.dirname(FILE), { recursive: true });
    fs.writeFileSync(FILE, JSON.stringify({ generatedBy: 'src/core/parity.test.ts', cases }, null, 1) + '\n');
  }

  it('match the committed fixtures exactly', () => {
    const saved = JSON.parse(fs.readFileSync(FILE, 'utf8')) as { cases: typeof cases };
    expect(saved.cases.length).toBe(cases.length);
    expect(saved.cases).toEqual(JSON.parse(JSON.stringify(cases)));
  });

  it('cover every reaction and action', () => {
    const reactions = new Set(cases.map((c) => c.expected.reaction));
    const actions = new Set(cases.map((c) => c.expected.action));
    expect(reactions.size).toBe(13);
    expect(actions.size).toBe(7);
  });
});
