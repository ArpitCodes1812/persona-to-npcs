import { react } from '@/core/engine';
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
    const input = { ...parsed.data, now: parsed.data.now ?? Date.now() };
    const llm = allowLlm(request) ? getLlm() : new Templates();
    return json(await react(input, llm));
  } catch (err) {
    return json({ error: (err as Error).message }, 500);
  }
}
