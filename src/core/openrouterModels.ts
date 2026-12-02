/**
 * OpenRouter's catalogue changes often, so the model is never hard-coded: ask GET /models
 * (public, no key needed) and pick. Default: a free NVIDIA Nemotron, fastest first.
 */
export const OPENROUTER_BASE = 'https://openrouter.ai/api/v1';

export interface OrModel {
  id: string;
  params: string[];
}

let cache: { models: OrModel[]; at: number } | null = null;

export async function listOpenRouterModels(): Promise<OrModel[]> {
  if (cache && Date.now() - cache.at < 10 * 60_000) return cache.models;
  const res = await fetch(`${OPENROUTER_BASE}/models`, { signal: AbortSignal.timeout(5000), cache: 'no-store' });
  if (!res.ok) throw new Error(`openrouter models ${res.status}`);
  const data = (await res.json()) as { data?: { id: string; supported_parameters?: string[] }[] };
  const models = (data.data ?? []).map((m) => ({ id: m.id, params: m.supported_parameters ?? [] }));
  cache = { models, at: Date.now() };
  return models;
}

/** Higher is better for one short line of dialogue: free, Nemotron, and fast. */
export function scoreOpenRouter(id: string): number {
  const s = id.toLowerCase();
  let n = 0;
  if (s.endsWith(':free')) n += 1000;
  if (s.startsWith('nvidia/') && s.includes('nemotron')) n += 500;
  if (/lightning|flash|instant|mini/.test(s)) n += 40;
  else if (/super/.test(s)) n += 30;
  else if (/nano/.test(s)) n += 20;
  else if (/ultra|550b|405b/.test(s)) n += 10;
  if (/(^|[-/])vl\b|omni|vision|audio|embed|guard|safety|reward/.test(s)) n -= 15;
  const ver = s.match(/nemotron-(\d+(?:\.\d+)?)/);
  if (ver) n += Number(ver[1]);
  return n;
}

export function pickOpenRouterModel(models: OrModel[], preferred?: string): OrModel | null {
  if (preferred) {
    const hit = models.find((m) => m.id === preferred);
    if (hit) return hit;
  }
  const chat = models.filter((m) => !/embed|moderation|whisper|tts|image/i.test(m.id));
  return chat.sort((a, b) => scoreOpenRouter(b.id) - scoreOpenRouter(a.id) || a.id.localeCompare(b.id))[0] ?? null;
}

export async function resolveOpenRouterModel(preferred?: string): Promise<OrModel> {
  try {
    const best = pickOpenRouterModel(await listOpenRouterModels(), preferred);
    if (best) return best;
  } catch {
    /* fall through */
  }
  return { id: preferred ?? 'nvidia/nemotron-3.5-lightning:free', params: [] };
}
