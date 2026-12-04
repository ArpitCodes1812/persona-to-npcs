import { validateLine } from './guardrails';
import type { ChatMessage, LlmProvider } from './llm';
import { REACTIONS, RELATION_WORDS } from './rules';
import type { Decision, DeedId, Knowledge, Memory, ReactInput, TraceStep } from './types';

const MAX_RETRIES = 2;

const SYSTEM = [
  'You write ONE short line of dialogue spoken by a villager in a medieval fantasy village game.',
  'Rules:',
  '- Match the given reaction and tone exactly. 1-2 sentences, under 160 characters.',
  '- No narration, no stage directions, no emojis, no quotes around the line.',
  '- If you address the player by name, write {player} literally. Never invent a name.',
  '- Base the line ONLY on the facts listed. Never invent events, places, people or history.',
  '  If memory is empty, the villager has never met the player and must not claim to know them.',
  '  Rumours count only if listed under "Heard about the player"; say they were heard, not seen, unless seen.',
  '- Never mention or guess gender, religion, caste, race, region, nationality, age or disability.',
  '- No real-world facts, links, slurs or threats of real-world harm. In-world threats (calling the iron golems) are fine.',
  'Reply as JSON: {"line": "..."}',
].join('\n');

const EVENT_TEXT: Record<string, string> = {
  interact: 'the player walked up and spoke to the villager',
  trade: 'the player just completed a trade with the villager',
  gift: 'the player gave the villager a gift',
  hit: 'the player just hit the villager',
  family_hurt: 'the player just hurt {relation}, and the villager saw it',
  family_killed: 'the player killed {relation}, and the villager knows it',
};

const DEED_TEXT: Record<DeedId, string> = {
  killed_villager: 'killed a villager',
  hurt_child: 'hurt a child',
  hurt_villager: 'attacked a villager',
  cured_villager: 'cured a zombie villager',
  defended_village: 'fought off monsters near the village',
  gift: 'gave a villager a gift',
};

export function describeKnowledge(k: Knowledge[] | undefined): string {
  if (!k || k.length === 0) return 'Heard about the player: nothing.';
  const parts = k.map((x) =>
    `they ${DEED_TEXT[x.deed]} (${x.how === 'saw' ? 'you saw it yourself' : x.hops <= 1 ? 'heard from someone who saw it' : 'only a rumour'})`,
  );
  return `Heard about the player (the only deeds you may mention): ${parts.join('; ')}.`;
}

function describeMemory(m: Memory): string {
  if (m.interactions <= 1) return 'Memory: none, this is the first time they meet.';
  const past = m.events
    .slice(0, -1)
    .map((e) => `${e.type.replace('_', ' ')}${e.relation ? ` (${e.relation})` : ''}`)
    .join(', ');
  return `Memory of this player: ${m.interactions - 1} earlier encounters (${past || 'details forgotten'}). Trust ${m.trust}, fear ${m.fear}, grudge ${m.grudge} (scales: trust -100..100, fear/grudge 0..100).`;
}

export function buildPrompt(input: ReactInput, d: Decision): ChatMessage[] {
  const v = input.villager;
  const t = v.traits;
  const def = REACTIONS[d.reaction];
  const relation = RELATION_WORDS[input.event.relation ?? 'sibling'];
  const p = input.player;
  const user = [
    `Villager: ${v.isChild ? 'a child' : 'an adult'}${v.profession && v.profession !== 'none' ? `, ${v.profession}` : ''}.`,
    `Personality (0-1): bravery ${t.bravery}, friendliness ${t.friendliness}, greed ${t.greed}, temper ${t.temper}.`,
    `What just happened: ${EVENT_TEXT[input.event.type].replace('{relation}', relation)}.`,
    `Player (gameplay facts only): level ${p.level}, armour tier ${p.armorTier}/5, ${p.holdingWeapon ? `holding a weapon (${p.heldItem ?? 'weapon'})` : 'not holding a weapon'}, health ${p.healthPct}%.`,
    describeMemory(d.memory),
    describeKnowledge(p.knowledge),
    `Reputation with this villager: ${p.reputation} (-100..100).`,
    `REACTION: ${d.reaction}. TONE: ${def.tone}.`,
    `Example of the right tone (do not copy): ${def.templates[0].replace('{relation}', relation)}`,
  ].join('\n');
  return [
    { role: 'system', content: SYSTEM },
    { role: 'user', content: user },
  ];
}

export function parseLine(input: string): string {
  // Reasoning models sometimes leak their thinking; only the answer counts.
  const raw = input.replace(/<think>[\s\S]*?<\/think>/gi, '').trim();
  try {
    const obj = JSON.parse(raw.slice(raw.indexOf('{'), raw.lastIndexOf('}') + 1)) as { line?: unknown };
    if (typeof obj.line === 'string') return obj.line.trim();
  } catch {
    /* fall through */
  }
  return raw.replace(/^["']|["']$/g, '').trim();
}

export interface Written {
  line: string;
  source: 'llm' | 'template';
}

/** Generate → validate → retry (≤2, with the failure reason) → template fallback, within a deadline. */
export async function writeLine(
  llm: LlmProvider,
  input: ReactInput,
  d: Decision,
  trace: TraceStep[],
  deadline: number,
): Promise<Written> {
  if (llm.name === 'templates') {
    trace.push({ step: 'fallback', detail: 'no AI key set (OPENROUTER_API_KEY / GROQ_API_KEY): using a safe template line' });
    return { line: d.templateLine, source: 'template' };
  }
  const messages = buildPrompt(input, d);
  for (let attempt = 0; attempt <= MAX_RETRIES; attempt++) {
    const left = deadline - Date.now();
    if (left < 800) {
      trace.push({ step: 'fallback', detail: 'out of time' });
      break;
    }
    try {
      const raw = await llm.complete(messages, { temperature: 0.9 - attempt * 0.2, timeoutMs: left });
      const line = parseLine(raw);
      trace.push({ step: 'generate', detail: `${await llm.model()} attempt ${attempt + 1}: "${line}"` });
      const check = validateLine(line, d.reaction);
      if (check.ok) {
        trace.push({ step: 'validate', detail: 'passed: length, safety, no protected traits, tone fits' });
        return { line, source: 'llm' };
      }
      trace.push({ step: 'validate', detail: `failed: ${check.reason}` });
      if (attempt < MAX_RETRIES) {
        trace.push({ step: 'retry', detail: 'asking again with the failure reason' });
        messages.push(
          { role: 'assistant', content: raw },
          { role: 'user', content: `Rejected: ${check.reason}. Write a different line that follows every rule. JSON only.` },
        );
      }
    } catch (err) {
      trace.push({ step: 'generate', detail: `error: ${(err as Error).message}` });
      break;
    }
  }
  trace.push({ step: 'fallback', detail: `using a safe template line for ${d.reaction}` });
  return { line: d.templateLine, source: 'template' };
}
