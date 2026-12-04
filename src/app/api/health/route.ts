import { getLlm } from '@/core/llm';
import { parseLine } from '@/core/writer';
import pkg from '../../../../package.json';
import { allowLlm, json, preflight } from '../_lib/http';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';
export const maxDuration = 15;

export function OPTIONS() {
  return preflight();
}

/**
 * GET /api/health: status and the active model.
 * GET /api/health?check=llm: also asks the model for one short line and times it.
 */
export async function GET(request?: Request) {
  const llm = getLlm();
  let model: string | null = null;
  try {
    model = await llm.model();
  } catch {
    model = null;
  }
  const body: Record<string, unknown> = {
    ok: true,
    service: 'living-villagers',
    version: pkg.version,
    llm: { provider: llm.name, model },
    time: new Date().toISOString(),
  };

  const check = request ? new URL(request.url).searchParams.get('check') : null;
  if (check === 'llm') {
    if (llm.name === 'templates') {
      body.llmCheck = { ok: false, error: 'no AI key set; villagers use template lines' };
    } else if (!allowLlm(request!)) {
      body.llmCheck = { ok: false, error: 'rate limited, try again in a minute' };
    } else {
      const start = Date.now();
      try {
        const raw = await llm.complete(
          [
            { role: 'system', content: 'You write one short line for a village farmer in a fantasy game. Reply as JSON: {"line": "..."}' },
            { role: 'user', content: 'Greet a traveller in under 12 words.' },
          ],
          { temperature: 0.7, timeoutMs: 9000 },
        );
        const line = parseLine(raw);
        body.llmCheck = { ok: line.length > 0, ms: Date.now() - start, line, ...(line ? {} : { error: 'empty reply' }) };
      } catch (err) {
        body.llmCheck = { ok: false, ms: Date.now() - start, error: (err as Error).message };
      }
    }
  }
  return json(body);
}
