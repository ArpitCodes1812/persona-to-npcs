import { describe, expect, it } from 'vitest';
import { decide, emptyMemory, fade, REACTIONS } from './rules';
import { validateLine } from './guardrails';
import { input, PLAYERS, PROFILES, T0 } from './testkit';
import type { Memory, ReactInput } from './types';
import { REACTION_IDS } from './types';

/** Run a play script against one villager, carrying memory forward like the plugin does. */
function play(steps: ((m: Memory | null, i: number) => ReactInput)[]) {
  let m: Memory | null = null;
  return steps.map((s, i) => {
    const d = decide(s(m, i));
    m = d.memory;
    return d;
  });
}

describe('when hit', () => {
  it('timid villagers get scared and flee', () => {
    const d = decide(input(PROFILES.timid, PLAYERS.newbie, 'hit'));
    expect([d.reaction, d.action]).toEqual(['fearful', 'flee']);
  });
  it('hot-tempered brave villagers fight back', () => {
    const d = decide(input(PROFILES.hothead, PLAYERS.newbie, 'hit'));
    expect([d.reaction, d.action]).toEqual(['defiant', 'fight_back']);
  });
  it('brave calm villagers call the golems', () => {
    const d = decide(input(PROFILES.brave, PLAYERS.newbie, 'hit'));
    expect([d.reaction, d.action]).toEqual(['angry', 'call_guards']);
  });
  it('even brave villagers flee from a heavily armed, notorious player', () => {
    const d = decide(input(PROFILES.average, PLAYERS.killer, 'hit'));
    expect(d.action).toBe('flee');
  });
  it('children always flee', () => {
    const d = decide(input(PROFILES.hothead, PLAYERS.newbie, 'hit', { isChild: true }));
    expect([d.reaction, d.action]).toEqual(['fearful', 'flee']);
  });
  it('raises fear and grudge, lowers trust', () => {
    const m = decide(input(PROFILES.average, PLAYERS.newbie, 'hit')).memory;
    expect(m.trust).toBeLessThan(0);
    expect(m.fear).toBeGreaterThan(0);
    expect(m.grudge).toBeGreaterThan(0);
  });
});

describe('family', () => {
  it('hurting a child makes the parent protective and hostile', () => {
    const d = decide(input(PROFILES.average, PLAYERS.newbie, 'family_hurt', { relation: 'child' }));
    expect(d.reaction).toBe('protective');
    expect(['fight_back', 'call_guards']).toContain(d.action);
    expect(d.templateLine).not.toContain('{relation}');
  });
  it('a killed relative brings grief and a lasting grudge', () => {
    const d = decide(input(PROFILES.kind, PLAYERS.newbie, 'family_killed', { relation: 'partner' }));
    expect(d.reaction).toBe('grieving');
    expect(d.memory.grudge).toBeGreaterThanOrEqual(60);
    const later = decide(input(PROFILES.kind, PLAYERS.newbie, 'interact', { memory: d.memory, now: T0 + 3600_000 }));
    expect([later.reaction, later.action]).toEqual(['resentful', 'refuse_trade']);
  });
});

describe('everyday', () => {
  it('reputation from gossip shapes first meetings and refusals; unwitnessed deeds change nothing', () => {
    expect(decide(input(PROFILES.average, PLAYERS.hero, 'interact')).reaction).toBe('curious');
    expect(decide(input(PROFILES.average, PLAYERS.unseen, 'interact'))).toEqual(decide(input(PROFILES.average, PLAYERS.newbie, 'interact')));
    const known = { ...decide(input(PROFILES.kind, PLAYERS.newbie, 'interact')).memory, interactions: 4, trust: 10 };
    const d = decide(input(PROFILES.kind, PLAYERS.infamous, 'trade', { memory: known }));
    expect(d.reaction).toBe('suspicious');
    expect(d.action).toBe('refuse_trade');
    expect(decide(input(PROFILES.kind, PLAYERS.newbie, 'trade', { memory: known })).reaction).toBe('trading');
  });

  it('first meeting is a stranger; a known villager-killer is met with suspicion', () => {
    expect(decide(input(PROFILES.average, PLAYERS.newbie, 'interact')).reaction).toBe('stranger');
    expect(decide(input(PROFILES.average, PLAYERS.killer, 'interact')).reaction).toBe('suspicious');
  });
  it('gifts build trust until the villager is friendly and gives back', () => {
    const ds = play(Array.from({ length: 6 }, () => (m) => input(PROFILES.kind, PLAYERS.newbie, 'gift', { memory: m })));
    expect(ds.every((d) => d.reaction === 'grateful')).toBe(true);
    expect(ds.at(-1)!.action).toBe('give_item');
    const after = decide(input(PROFILES.kind, PLAYERS.newbie, 'interact', { memory: ds.at(-1)!.memory }));
    expect(after.reaction).toBe('friendly');
    expect(after.action).toBe('discount');
  });
  it('greedy villagers never discount', () => {
    const ds = play(Array.from({ length: 8 }, () => (m) => input(PROFILES.greedy, PLAYERS.newbie, 'gift', { memory: m })));
    const after = decide(input(PROFILES.greedy, PLAYERS.newbie, 'interact', { memory: ds.at(-1)!.memory }));
    expect(after.action).not.toBe('discount');
  });
  it('drama scales memory changes', () => {
    const calm = decide(input(PROFILES.average, PLAYERS.newbie, 'hit', { drama: 0.5 })).memory;
    const wild = decide(input(PROFILES.average, PLAYERS.newbie, 'hit', { drama: 2 })).memory;
    expect(Math.abs(wild.trust)).toBeGreaterThan(Math.abs(calm.trust));
    expect(wild.grudge).toBeGreaterThan(calm.grudge);
  });
});

describe('memory', () => {
  it('fades over time, grudges more slowly, and stays in range', () => {
    const m: Memory = { ...emptyMemory(), trust: -80, fear: 90, respect: -40, grudge: 80, interactions: 3, lastSeen: T0 };
    const f = fade(m, T0 + 72 * 3600_000, 72);
    expect(f.trust).toBe(-40);
    expect(f.fear).toBe(45);
    expect(f.grudge).toBe(57);
  });
  it('never leaves its bounds, however extreme the script', () => {
    const ds = play(Array.from({ length: 40 }, (_, i) => (m) => input(PROFILES.hothead, PLAYERS.knight, i % 2 ? 'family_killed' : 'hit', { memory: m, relation: 'child', drama: 3 })));
    for (const d of ds) {
      expect(d.memory.trust).toBeGreaterThanOrEqual(-100);
      expect(d.memory.fear).toBeLessThanOrEqual(100);
      expect(d.memory.grudge).toBeLessThanOrEqual(100);
      expect(d.memory.events.length).toBeLessThanOrEqual(6);
    }
  });
});

describe('templates', () => {
  it('every template line passes its own reaction guardrails', () => {
    for (const id of REACTION_IDS) {
      for (const t of REACTIONS[id].templates) {
        const line = t.replace('{relation}', 'my child');
        expect(validateLine(line, id), `${id}: ${line}`).toEqual({ ok: true });
      }
    }
  });
});
