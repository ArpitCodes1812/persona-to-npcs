import { beforeEach, describe, expect, it } from 'vitest';
import { GET } from '@/app/api/health/route';
import { OPTIONS, POST } from '@/app/api/react/route';
import { PLAYERS, PROFILES, T0 } from './testkit';

const valid = {
  villager: { id: 'v-1', traits: PROFILES.timid, isChild: false, profession: 'farmer' },
  player: PLAYERS.newbie,
  event: { type: 'hit' },
  memory: null,
  now: T0,
};

const post = (body: unknown) =>
  POST(new Request('http://x/api/react', { method: 'POST', body: typeof body === 'string' ? body : JSON.stringify(body) }));

describe('API', () => {
  beforeEach(() => {
    delete process.env.GROQ_API_KEY;
    delete process.env.OPENROUTER_API_KEY;
  });

  it('POST /api/react returns a full reaction with CORS', async () => {
    const res = await post(valid);
    expect(res.status).toBe(200);
    expect(res.headers.get('access-control-allow-origin')).toBe('*');
    const body = await res.json();
    expect(body).toMatchObject({ reaction: 'fearful', action: 'flee', source: 'template', model: null });
    expect(typeof body.line).toBe('string');
    expect(body.memory.interactions).toBe(1);
    expect(body.trace.length).toBeGreaterThan(2);
  });

  it('rejects bad input with 400', async () => {
    expect((await post('not json')).status).toBe(400);
    expect((await post({ ...valid, event: { type: 'dance' } })).status).toBe(400);
    expect((await post({ ...valid, villager: { ...valid.villager, traits: { ...PROFILES.timid, bravery: 7 } } })).status).toBe(400);
    const k = (deed: string) => ({ ...valid, player: { ...valid.player, knowledge: [{ deed, how: 'heard', hops: 1 }] } });
    expect((await post(k('stole_a_horse'))).status).toBe(400);
    expect((await post(k('hurt_child'))).status).toBe(200);
    const six = Array.from({ length: 6 }, () => ({ deed: 'gift', how: 'saw', hops: 0 }));
    expect((await post({ ...valid, player: { ...valid.player, knowledge: six } })).status).toBe(400);
  });

  it('answers CORS preflight', () => {
    const res = OPTIONS();
    expect(res.status).toBe(204);
    expect(res.headers.get('access-control-allow-methods')).toContain('POST');
  });

  it('GET /api/health reports templates mode without a key', async () => {
    const body = await (await GET()).json();
    expect(body).toMatchObject({ ok: true, llm: { provider: 'templates', model: null } });
  });

  it('accepts a caller time budget and rejects silly ones', async () => {
    expect((await post({ ...valid, budgetMs: 4500 })).status).toBe(200);
    expect((await post({ ...valid, budgetMs: 50 })).status).toBe(400);
    expect((await post({ ...valid, budgetMs: 60000 })).status).toBe(400);
  });

  it('GET /api/health?check=llm explains when there is no key', async () => {
    const body = await (await GET(new Request('http://x/api/health?check=llm'))).json();
    expect(body.llmCheck).toMatchObject({ ok: false });
    expect(body.llmCheck.error).toContain('no AI key');
  });
});
