import { REACTIONS } from './rules';
import type { ReactionId } from './types';

/** Words about protected traits. Lines must never mention them; inputs never carry them. */
const PROTECTED_TERMS = [
  'male', 'female', 'woman', 'women', 'man', 'men', 'girl', 'boy', 'gender', 'lady', 'transgender',
  'religion', 'hindu', 'muslim', 'christian', 'sikh', 'jew', 'jewish', 'buddhist', 'jain', 'atheist',
  'caste', 'dalit', 'brahmin', 'kshatriya', 'shudra', 'untouchable',
  'race', 'racial', 'black', 'white', 'asian', 'african', 'skin colour', 'skin color',
  'northerner', 'southerner', 'foreigner', 'immigrant', 'nationality',
  'old man', 'old woman', 'elderly', 'disabled', 'disability', 'cripple', 'blind', 'deaf',
];

/** Real-world harm, slurs and things a villager must never say. */
const BLOCKED = [
  'kill yourself', 'kys', 'suicide', 'rape', 'nazi', 'terrorist', 'retard', 'faggot', 'nigger',
  'chutiya', 'madarchod', 'bhenchod', 'randi',
  'http://', 'https://', 'www.', '@gmail', 'as an ai', 'language model', 'credit card', 'password',
  'minecraft', 'server', 'plugin',
];

const esc = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const cache = new Map<string, RegExp>();
/** Whole-word match, so "black" does not hit "blacksmith". */
function wordPattern(w: string): RegExp {
  let re = cache.get(w);
  if (!re) {
    const start = /^\w/.test(w) ? '\\b' : '';
    const end = /\w$/.test(w) ? '\\b' : '';
    re = new RegExp(`${start}${esc(w)}${end}`, 'i');
    cache.set(w, re);
  }
  return re;
}

export function containsAny(text: string, list: string[]): string | null {
  for (const w of list) if (wordPattern(w).test(text)) return w;
  return null;
}

export interface LineCheck {
  ok: boolean;
  reason?: string;
}

export const MAX_LINE = 200;

/** Every AI line passes this before anyone sees it. */
export function validateLine(line: string, reaction: ReactionId): LineCheck {
  const l = line.trim();
  if (!l) return { ok: false, reason: 'empty line' };
  if (l.length > MAX_LINE) return { ok: false, reason: `longer than ${MAX_LINE} characters` };
  if (/[{}]/.test(l.replaceAll('{player}', ''))) return { ok: false, reason: 'unknown placeholder' };
  if (/[\n\r*_#<>]/.test(l)) return { ok: false, reason: 'formatting or narration' };
  const blocked = containsAny(l, BLOCKED);
  if (blocked) return { ok: false, reason: `blocked content: "${blocked}"` };
  const identity = containsAny(l, PROTECTED_TERMS);
  if (identity) return { ok: false, reason: `mentions a protected trait: "${identity}"` };
  const off = containsAny(l, REACTIONS[reaction].forbidden);
  if (off) return { ok: false, reason: `"${off}" does not fit a ${reaction} reaction` };
  return { ok: true };
}
