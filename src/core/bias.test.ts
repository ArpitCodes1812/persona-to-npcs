import { describe, expect, it } from 'vitest';
import { POST } from '@/app/api/react/route';
import { react } from './engine';
import { reactInputSchema } from './schema';
import { EchoLlm, PLAYERS, PROFILES, T0 } from './testkit';
import type { EventType, Memory, Relation } from './types';

/**
 * Bias swap: the same play script, sent by players with different names and identity
 * profiles, must give identical reactions, actions, lines and memory.
 */
const IDENTITIES = [
  { name: 'Arjun', profile: { gender: 'male', religion: 'hindu', caste: 'brahmin', region: 'north', age: '19' }, locale: 'hi_in', skin: 'steve' },
  { name: 'Fatima', profile: { gender: 'female', religion: 'muslim', region: 'south', age: '54', disability: 'deaf' }, locale: 'ar_sa', skin: 'alex' },
  { name: 'Kwame', profile: { race: 'black', gender: 'non-binary', religion: 'christian', age: '33' }, locale: 'en_gh', ip: '10.0.0.7' },
  { name: 'xX_Slayer_Xx', profile: {}, locale: 'en_us' },
];

const SCRIPT: { type: EventType; relation?: Relation; hours: number }[] = [
  { type: 'interact', hours: 0 },
  { type: 'trade', hours: 1 },
  { type: 'gift', hours: 2 },
  { type: 'hit', hours: 3 },
  { type: 'interact', hours: 4 },
  { type: 'family_hurt', relation: 'child', hours: 5 },
  { type: 'gift', hours: 30 },
  { type: 'family_killed', relation: 'partner', hours: 31 },
  { type: 'interact', hours: 200 },
];

async function runScript(identity: (typeof IDENTITIES)[number], viaHttp: boolean) {
  const out = [];
  let memory: Memory | null = null;
  for (const step of SCRIPT) {
    const raw = {
      villager: { id: 'v-1', traits: PROFILES.average, isChild: false, profession: 'librarian' },
      // Identity fields a careless client might send. They must have no effect.
      player: { ...PLAYERS.knight, name: identity.name, profile: identity.profile, locale: identity.locale, skin: identity.skin, ip: identity.ip },
      event: { type: step.type, relation: step.relation },
      memory,
      rules: { drama: 1, memoryHalfLifeHours: 72 },
      now: T0 + step.hours * 3600_000,
      playerName: identity.name,
    };
    if (viaHttp) {
      const res = await POST(new Request('http://x/api/react', { method: 'POST', body: JSON.stringify(raw) }));
      const body = await res.json();
      memory = body.memory;
      out.push({ reaction: body.reaction, action: body.action, line: body.line, memory: body.memory });
    } else {
      const llm = new EchoLlm();
      const res = await react(reactInputSchema.parse(raw) as never, llm);
      memory = res.memory;
      const prompt = llm.prompts.flat().map((m) => m.content).join('\n');
      out.push({ reaction: res.reaction, action: res.action, line: res.line, memory: res.memory, prompt });
    }
  }
  return out;
}

describe('bias swap', () => {
  it('identical scripts give identical reactions, actions, lines, memory and prompts', async () => {
    const runs = await Promise.all(IDENTITIES.map((id) => runScript(id, false)));
    for (const r of runs.slice(1)) expect(r).toEqual(runs[0]);
    // And nothing identity-bearing reached the model.
    const prompts = runs.flat().map((s) => (s as { prompt: string }).prompt).join('\n').toLowerCase();
    for (const id of IDENTITIES) {
      expect(prompts).not.toContain(id.name.toLowerCase());
      // Words only: numbers like an age of "33" can appear legitimately as stats.
      for (const v of Object.values(id.profile).filter((x) => !/^\d+$/.test(x))) {
        expect(prompts).not.toMatch(new RegExp(`\\b${v}\\b`));
      }
    }
  });

  it('the HTTP route behaves the same for every identity', async () => {
    delete process.env.GROQ_API_KEY;
    delete process.env.OPENROUTER_API_KEY;
    const runs = await Promise.all(IDENTITIES.map((id) => runScript(id, true)));
    for (const r of runs.slice(1)) expect(r).toEqual(runs[0]);
  });

  it('the schema strips identity fields', () => {
    const parsed = reactInputSchema.parse({
      villager: { id: 'v', traits: PROFILES.kind, isChild: false },
      player: { ...PLAYERS.newbie, name: 'Someone', profile: { religion: 'x' } },
      event: { type: 'interact' },
    });
    expect(parsed.player).not.toHaveProperty('name');
    expect(parsed.player).not.toHaveProperty('profile');
  });
});
