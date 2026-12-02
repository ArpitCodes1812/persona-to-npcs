/** CORS: any game server or browser preview may call the API. */
export const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type',
  'Access-Control-Max-Age': '86400',
};

export function json(body: unknown, status = 200): Response {
  return Response.json(body, { status, headers: { ...CORS, 'Cache-Control': 'no-store' } });
}

export function preflight(): Response {
  return new Response(null, { status: 204, headers: CORS });
}

/**
 * Best-effort per-instance limit on LLM use per client, so one caller can't burn the key.
 * Over the limit, the request still succeeds, just with a template line.
 */
const WINDOW_MS = 60_000;
const LLM_PER_WINDOW = 60;
const hits = new Map<string, { start: number; n: number }>();

export function allowLlm(request: Request): boolean {
  const ip = request.headers.get('x-forwarded-for')?.split(',')[0]?.trim() || 'local';
  const now = Date.now();
  const h = hits.get(ip);
  if (!h || now - h.start > WINDOW_MS) {
    hits.set(ip, { start: now, n: 1 });
    if (hits.size > 5000) hits.clear();
    return true;
  }
  h.n++;
  return h.n <= LLM_PER_WINDOW;
}
