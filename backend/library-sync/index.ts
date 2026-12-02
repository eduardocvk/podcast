const allowedOrigins = new Set(['https://eduardocvk.github.io', 'https://podcast.local']);
const codePattern = /^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{26}$/;
const service = () => Deno.env.get('SUPABASE_SERVICE_ROLE_KEY') ?? '';
const base = () => `${Deno.env.get('SUPABASE_URL')}/rest/v1`;

class RequestError extends Error {
  constructor(public status: number, message: string) { super(message); }
}

async function hash(data: string) {
  const buffer = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(data)));
  return [...buffer].map(value => value.toString(16).padStart(2, '0')).join('');
}

async function db(path: string, method: string, value?: unknown) {
  const secret = service();
  const response = await fetch(`${base()}/${path}`, {
    method,
    headers: { apikey: secret, Authorization: `Bearer ${secret}`, 'Content-Type': 'application/json', Prefer: 'return=representation' },
    body: value === undefined ? undefined : JSON.stringify(value),
    signal: AbortSignal.timeout(9000),
  });
  if (!response.ok) throw new RequestError(response.status === 409 ? 409 : 502, 'No se pudo guardar la biblioteca compartida.');
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

async function readJson(request: Request) {
  const reader = request.body?.getReader();
  if (!reader) throw new RequestError(400, 'Falta la biblioteca.');
  const decoder = new TextDecoder();
  let length = 0;
  const buffer = [];
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    length += value.byteLength;
    if (length > 1800000) { await reader.cancel(); throw new RequestError(413, 'La biblioteca supera el tamaño permitido.'); }
    buffer.push(decoder.decode(value, { stream: true }));
  }
  try { return JSON.parse(buffer.join('') + decoder.decode()); }
  catch { throw new RequestError(400, 'La biblioteca no es válida.'); }
}

function safeText(value: unknown, limit: number, required = false) {
  if (typeof value !== 'string' || value.length > limit || required && !value.trim()) {
    throw new RequestError(400, 'La biblioteca contiene un campo no válido.');
  }
  return value;
}

function link(value: unknown) {
  try {
    const address = new URL(safeText(value, 3500, true));
    if (['https:', 'http:'].includes(address.protocol) && !address.username && !address.password) return address.href;
  } catch { /* Report the field to the client without echoing its contents. */ }
  throw new RequestError(400, 'Una dirección de la biblioteca no es válida.');
}

function episode(value: any) {
  const duration = typeof value?.duration === 'number' && Number.isFinite(value.duration) && value.duration >= 0 && value.duration <= 2000000 ? Math.floor(value.duration) : undefined;
  const artwork = typeof value?.artwork === 'string' && value.artwork ? link(value.artwork) : undefined;
  return { id: safeText(value?.id, 2048, true), title: safeText(value?.title, 300, true), date: safeText(value?.date ?? '', 40), audio: link(value?.audio), mime: safeText(value?.mime ?? '', 80), key: safeText(value?.key, 12000, true), podcast: safeText(value?.podcast ?? '', 300), ...(duration !== undefined ? { duration } : {}), ...(artwork ? { artwork } : {}) };
}

function items<T>(value: unknown, max: number, convert: (item: any) => T, key: (item: T) => string) {
  if (!Array.isArray(value) || value.length > max) throw new RequestError(400, 'La biblioteca supera sus límites de elementos.');
  const clean = new Map<string, T>();
  for (const raw of value) { const item = convert(raw); clean.set(key(item), item); }
  return [...clean.values()];
}

function snapshot(value: any) {
  return {
    podcasts: items(value?.podcasts, 150, x => ({ feed: link(x?.feed), catalogueId: safeText(x?.catalogueId ?? '', 30), title: safeText(x?.title, 300, true), author: safeText(x?.author ?? '', 300), ...(x?.artwork ? { artwork: link(x.artwork) } : {}) }), x => x.feed),
    playlists: items(value?.playlists, 150, x => ({ id: safeText(x?.id, 100, true), name: safeText(x?.name, 80, true), entries: items(x?.entries, 500, episode, x => x.key) }), x => x.id),
    history: items(value?.history, 250, x => {
      if (typeof x?.position !== 'number' || !Number.isFinite(x.position) || x.position < 0 || typeof x?.complete !== 'boolean' || !Number.isSafeInteger(x?.updatedAt) || x.updatedAt < 0) {
        throw new RequestError(400, 'El historial contiene una posición no válida.');
      }
      return { ...episode(x), position: x.position, complete: x.complete, updatedAt: x.updatedAt };
    }, x => x.key),
  };
}

function preserveMetadata(next: any, previous: any) {
  const podcasts = new Map(previous.podcasts.map((item: any) => [item.feed, item]));
  for (const item of next.podcasts) { const old: any = podcasts.get(item.feed); if (!item.artwork && old?.artwork) item.artwork = old.artwork; }
  const episodes = new Map([...previous.playlists.flatMap((list: any) => list.entries), ...previous.history].map((item: any) => [item.key, item]));
  for (const item of [...next.playlists.flatMap((list: any) => list.entries), ...next.history]) {
    const old: any = episodes.get(item.key);
    if (!item.artwork && old?.artwork) item.artwork = old.artwork;
    if (!(item.duration > 0) && old?.duration > 0) item.duration = old.duration;
  }
  return next;
}

Deno.serve(async (request: Request) => {
  const origin = request.headers.get('Origin');
  const headers: Record<string, string> = {
    'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'Vary': 'Origin',
    'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE, OPTIONS',
    'Access-Control-Allow-Headers': 'Content-Type, X-Podcast-Library',
  };
  if (origin && allowedOrigins.has(origin)) headers['Access-Control-Allow-Origin'] = origin;
  const answer = (value: unknown, status = 200) => new Response(status === 204 ? null : JSON.stringify(value), { status, headers });
  if (request.method === 'OPTIONS') return answer(null, 204);
  if (origin && !allowedOrigins.has(origin)) return answer({ error: 'Origen no autorizado.' }, 403);
  const url = new URL(request.url);
  try {
    const code = request.headers.get('X-Podcast-Library') ?? '';
    if (!codePattern.test(code)) throw new RequestError(401, 'El código de biblioteca no es válido.');
    const keyHash = await hash(code);
    const path = `podcast_shared_libraries?key_hash=eq.${keyHash}`;
    if (request.method === 'POST') {
      const ip = request.headers.get('x-forwarded-for')?.split(',')[0].trim() || 'unknown';
      const fingerprint = await hash(`${service()}:library:${ip}`);
      if (!await db('rpc/podcast_watch_pair_allowed', 'POST', { p_fingerprint: fingerprint })) throw new RequestError(429, 'Demasiados intentos. Espera unos minutos.');
      const payload = await readJson(request);
      const value = snapshot(payload?.snapshot);
      const [row] = await db('podcast_shared_libraries?select=revision,updated_at', 'POST', { key_hash: keyHash, snapshot: value });
      return answer({ revision: row.revision, updatedAt: row.updated_at });
    }
    if (request.method === 'GET') {
      const [row] = await db(`${path}&select=revision,updated_at,snapshot`, 'GET');
      if (!row) throw new RequestError(404, 'No se encontró una biblioteca con ese código.');
      if (url.searchParams.get('since') === String(row.revision)) return answer({ revision: row.revision, updatedAt: row.updated_at });
      return answer({ revision: row.revision, updatedAt: row.updated_at, snapshot: snapshot(row.snapshot) });
    }
    if (request.method === 'PUT') {
      const payload = await readJson(request);
      const revision = payload?.revision;
      if (!Number.isInteger(revision) || revision < 1 || revision >= 2147483647) throw new RequestError(400, 'La revisión no es válida.');
      const [current] = await db(`${path}&revision=eq.${revision}&select=snapshot`, 'GET');
      if (!current) throw new RequestError(409, 'Hay cambios de otro dispositivo.');
      const value = preserveMetadata(snapshot(payload.snapshot), snapshot(current.snapshot));
      const [row] = await db(`${path}&revision=eq.${revision}&select=revision,updated_at`, 'PATCH', {
        revision: revision + 1, updated_at: new Date().toISOString(), snapshot: value,
      });
      if (!row) throw new RequestError(409, 'Hay cambios de otro dispositivo.');
      return answer({ revision: row.revision, updatedAt: row.updated_at });
    }
    if (request.method === 'DELETE') {
      await db(`${path}&select=revision`, 'DELETE');
      return answer({ ok: true });
    }
    return answer({ error: 'Acción no disponible.' }, 405);
  } catch (error) {
    if (error instanceof RequestError) return answer({ error: error.message }, error.status);
    return answer({ error: 'No se pudo conectar con la biblioteca compartida.' }, 502);
  }
});

