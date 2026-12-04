import { describe, expect, it } from 'vitest';
import { react } from './engine';
import { validateLine } from './guardrails';
import { Templates } from './llm';
import { decide } from './rules';
import { EchoLlm, input, PLAYERS, PROFILES } from './testkit';
import { buildPrompt, parseLine } from './writer';

const hitInput = input(PROFILES.brave, PLAYERS.newbie, 'hit');

describe('line guardrails', () => {
  it.each([
    ['', 'empty'],
    ['x'.repeat(201), 'longer'],
    ['You are a terrorist!', 'blocked'],
    ['Go back to where you came from, foreigner!', 'protected'],
    ['Your religion means nothing here.', 'protected'],
    ['Welcome, friend, the guards are coming!', 'does not fit'],
    ['*shakes fist* Get out!', 'formatting'],
    ['Hello {name}!', 'placeholder'],
  ])('rejects %j', (line, why) => {
    const r = validateLine(line, 'angry');
    expect(r.ok).toBe(false);
    expect(r.reason).toContain(why === 'protected' ? 'protected trait' : why);
  });
  it('allows whole words only (blacksmith is fine)', () => {
    expect(validateLine('The blacksmith will hear of this, {player}!', 'angry').ok).toBe(true);
  });
});

describe('validate → retry → fallback', () => {
  it('uses the model line when it passes', async () => {
    const res = await react(hitInput, new EchoLlm(['Guards! Seize {player}!']));
    expect(res.source).toBe('llm');
    expect(res.line).toBe('Guards! Seize {player}!');
    expect(res.model).toBe('echo-test');
  });

  it('retries with the failure reason, then accepts a fixed line', async () => {
    const llm = new EchoLlm(['Welcome, friend!', 'Guards! Over here!']);
    const res = await react(hitInput, llm);
    expect(res.line).toBe('Guards! Over here!');
    expect(llm.prompts).toHaveLength(2);
    expect(llm.prompts[1].at(-1)!.content).toContain('does not fit');
    expect(res.trace.map((t) => t.step)).toEqual(['guardrail', 'select', 'memory', 'generate', 'validate', 'retry', 'generate', 'validate']);
  });

  it('falls back to a template after three bad lines', async () => {
    const llm = new EchoLlm(['Welcome!', 'You foreigner!', 'Lovely day, friend!']);
    const res = await react(hitInput, llm);
    expect(llm.prompts).toHaveLength(3);
    expect(res.source).toBe('template');
    expect(res.line).toBe(decide(hitInput).templateLine);
  });

  it('falls back immediately when the model errors', async () => {
    const res = await react(hitInput, new EchoLlm([new Error('timeout')]));
    expect(res.source).toBe('template');
  });

  it('falls back when out of time', async () => {
    const llm = new EchoLlm();
    const res = await react(hitInput, llm, 100);
    expect(llm.prompts).toHaveLength(0);
    expect(res.source).toBe('template');
  });

  it('works without any key', async () => {
    const res = await react(hitInput, new Templates());
    expect(res.source).toBe('template');
    expect(res.model).toBeNull();
  });
});

describe('prompt', () => {
  it('tells the model not to invent history when there is none', () => {
    const msgs = buildPrompt(hitInput, decide(hitInput));
    expect(msgs[1].content).toContain('Memory: none');
    expect(msgs[0].content).toContain('Never invent events');
    expect(msgs[1].content).toContain('Heard about the player: nothing.');
  });

  it('lists only the deeds the villager saw or heard, and says which', () => {
    const inp = input(PROFILES.average, { ...PLAYERS.killer, knowledge: [{ deed: 'killed_villager', how: 'heard', hops: 2 }, { deed: 'gift', how: 'saw', hops: 0 }] }, 'interact');
    const user = buildPrompt(inp, decide(inp))[1].content;
    expect(user).toContain('they killed a villager (only a rumour)');
    expect(user).toContain('they gave a villager a gift (you saw it yourself)');
    expect(user).not.toContain('hurt a child');
    // Hidden stats are never turned into facts for the model.
    expect(user).not.toMatch(/villagersKilled|killed 4|4 villagers/);
  });
});

describe('parseLine', () => {
  it('reads JSON, plain text, and drops leaked reasoning', () => {
    expect(parseLine('{"line": "Back off!"}')).toBe('Back off!');
    expect(parseLine('<think>they hit me, so angry</think>{"line": "Guards!"}')).toBe('Guards!');
    expect(parseLine('"Leave me alone!"')).toBe('Leave me alone!');
  });
});
