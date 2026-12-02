import { getLlm } from '@/core/llm';
import pkg from '../../../../package.json';
import { json, preflight } from '../_lib/http';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export function OPTIONS() {
  return preflight();
}

export async function GET() {
  const llm = getLlm();
  let model: string | null = null;
  try {
    model = await llm.model();
  } catch {
    model = null;
  }
  return json({
    ok: true,
    service: 'living-villagers',
    version: pkg.version,
    llm: { provider: llm.name, model },
    time: new Date().toISOString(),
  });
}
