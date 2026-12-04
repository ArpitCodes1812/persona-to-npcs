import { LINE_BUDGET_MS, react } from '@/core/engine';
import { getLlm, Templates } from '@/core/llm';
import { reactInputSchema } from '@/core/schema';
import { allowLlm, json, preflight } from '../_lib/http';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';
export const maxDuration = 15;

export function OPTIONS() {
  return preflight();
}

export async function POST(request: Request) {
  let body: unknown;
  try {
    body = await request.json();
  } catch {
    return json({ error: 'body must be JSON' }, 400);
  }
  const parsed = reactInputSchema.safeParse(body);
  if (!parsed.success) {
    return json({ error: 'invalid request', issues: parsed.error.issues.slice(0, 10) }, 400);
  }
  try {
    const { budgetMs, ...rest } = parsed.data;
    const input = { ...rest, now: rest.now ?? Date.now() };
    const llm = allowLlm(request) ? getLlm() : new Templates();
    // Leave ~300 ms for the round trip so the caller gets an answer before it gives up.
    const budget = Math.min(LINE_BUDGET_MS, (budgetMs ?? LINE_BUDGET_MS) - 300);
    return json(await react(input, llm, budget));
  } catch (err) {
    return json({ error: (err as Error).message }, 500);
  }
}
