const webOrigin = 'https://eduardocvk.github.io';
const headers = {
  'Access-Control-Allow-Origin': webOrigin,
  'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type, X-Podcast-Key',
  'Content-Type': 'application/json',
  'Cache-Control': 'no-store',
  'Vary': 'Origin',
};
const env = (name: string) => Deno.env.get(name) ?? '';
const api = () => `${env('SUPABASE_URL')}/rest/v1`;
const tokenPattern = /^[a-f0-9]{64}$/;
const idPattern = /^[a-f0-9]{32}$/;
const codePattern = /^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{10}$/;
const emptySelection = { revision: 'empty', lists: [], episodes: [] };

class HttpError extends Error {
  constructor(public status: number, message: string) { super(message); }
}

function respond(body: unknown, status = 200) { return new Response(JSON.stringify(body), { status, headers }); }
function hex(bytes: Uint8Array) { return [...bytes].map(byte => byte.toString(16).padStart(2, '0')).join(''); }
function token() { return hex(crypto.getRandomValues(new Uint8Array(32))); }
async function hash(value: string) { return hex(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value)))); }

async function db(route: string, method = 'GET', body?: unknown, returning = false) {
  const key = env('SUPABASE_SERVICE_ROLE_KEY');
  const response = await fetch(`${api()}/${route}`, {
    method,
    headers: { apikey: key, Authorization: `Bearer ${key}`, 'Content-Type': 'application/json', ...(returning ? { Prefer: 'return=representation' } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(8000),
  });
  if (!response.ok) throw new HttpError(response.status === 409 ? 409 : 502, 'No se pudo guardar la sincronización.');
  const content = await response.text();
  return content ? JSON.parse(content) : null;
}

function channels(filters: Record<string, string> = {}) {
  return `podcast_watch_channels?${new URLSearchParams(filters)}`;
}

async function body(req: Request) {
  const reader = req.body?.getReader();
  if (!reader) throw new HttpError(400, 'Faltan datos.');
  const decoder = new TextDecoder();
  let payload = '';
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > 38000) { await reader.cancel(); throw new HttpError(413, 'La selección es demasiado grande.'); }
    payload += decoder.decode(value, { stream: true });
  }
  try { return JSON.parse(payload + decoder.decode()); }
  catch { throw new HttpError(400, 'Los datos no son válidos.'); }
}

function normalizedText(value: unknown, max: number) {
  if (typeof value !== 'string' || !value.trim() || value.length > max) throw new HttpError(400, 'Revisa el nombre o título de la selección.');
  return value.trim();
}

function normalizeSelection(data: any) {
  if (!Array.isArray(data?.lists) || data.lists.length > 3 || !Array.isArray(data?.episodes) || data.episodes.length > 12) throw new HttpError(400, 'Puedes enviar hasta tres listas y doce episodios.');
  const ids = new Set<string>();
  const episodes = data.episodes.map((episode: any) => {
    if (!idPattern.test(episode?.id) || ids.has(episode.id) || !['mp3', 'm4a', 'wav'].includes(episode.format)) throw new HttpError(400, 'Hay un episodio no válido.');
    ids.add(episode.id);
    let url: URL;
    try { url = new URL(episode.url); }
    catch { throw new HttpError(400, 'La dirección del audio no es válida.'); }
    const host = url.hostname;
    if (url.protocol !== 'https:' || url.username || url.password || url.port || url.href.length > 1500 || !host.includes('.') || /^\d+(\.\d+){3}$/.test(host) || /\.(localhost|local|internal|test|invalid|example|lan|home)$/.test(host)) throw new HttpError(400, 'Para Garmin, el audio debe tener una dirección pública HTTPS.');
    const publisherUrl = url.href;
    return { id: episode.id, title: normalizedText(episode.title, 90), podcast: normalizedText(episode.podcast, 65), url: publisherUrl, format: episode.format };
  });
  const referenced = new Set<string>();
  const lists = data.lists.map((list: any) => {
    if (!Array.isArray(list?.ids) || !list.ids.length || list.ids.length > 12 || new Set(list.ids).size !== list.ids.length || list.ids.some((id: string) => !ids.has(id))) throw new HttpError(400, 'Hay una lista con episodios no válidos.');
    for (const id of list.ids) referenced.add(id);
    return { name: normalizedText(list.name, 50), ids: list.ids };
  });
  if (referenced.size !== ids.size) throw new HttpError(400, 'Todos los episodios deben pertenecer a una lista.');
  return { revision: crypto.randomUUID(), lists, episodes };
}

async function verify(req: Request, column: 'owner_hash' | 'watch_hash') {
  const key = req.headers.get('X-Podcast-Key') ?? '';
  if (!tokenPattern.test(key)) throw new HttpError(401, 'Vuelve a vincular el reloj.');
  return { [column]: `eq.${await hash(key)}` };
}

async function pairLimit(req: Request) {
  const ip = req.headers.get('x-forwarded-for')?.split(',')[0].trim() || 'unknown';
  const fingerprint = await hash(`${env('SUPABASE_SERVICE_ROLE_KEY')}:${ip}`);
  if (!await db('rpc/podcast_watch_pair_allowed', 'POST', { p_fingerprint: fingerprint })) throw new HttpError(429, 'Demasiados intentos. Espera unos minutos.');
}

Deno.serve(async (req: Request) => {
  if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers });
  const action = new URL(req.url).searchParams.get('action');
  const method = req.method;
  try {
    if (action === 'pair' && method === 'POST') {
      await pairLimit(req);
      const alphabet = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
      const code = [...crypto.getRandomValues(new Uint8Array(10))].map(value => alphabet[value & 31]).join('');
      const watchKey = token();
      await db(channels(), 'POST', { watch_hash: await hash(watchKey), pair_hash: await hash(code), selection: emptySelection });
      return respond({ code, key: watchKey, ttl: 900 });
    }
    if (action === 'claim' && method === 'POST') {
      await pairLimit(req);
      const data = await body(req);
      const code = typeof data?.code === 'string' ? data.code.toUpperCase().replace(/[\s-]/g, '') : '';
      if (!codePattern.test(code)) throw new HttpError(400, 'Introduce los diez caracteres que muestra el reloj.');
      const ownerKey = token();
      const result = await db(channels({ pair_hash: `eq.${await hash(code)}`, owner_hash: 'is.null', created_at: `gte.${new Date(Date.now() - 900000).toISOString()}`, select: 'watch_hash' }), 'PATCH', { owner_hash: await hash(ownerKey), pair_hash: null }, true);
      if (!result.length) throw new HttpError(404, 'El código ha caducado o ya se usó. Genera otro en el reloj.');
      return respond({ key: ownerKey });
    }
    if (action === 'owner' && ['GET', 'PUT', 'DELETE'].includes(method)) {
      const query = await verify(req, 'owner_hash');
      if (method === 'GET') {
        const result = await db(channels({ ...query, select: 'selection,updated_at,last_sync_at' }));
        if (!result.length) throw new HttpError(401, 'Vuelve a vincular el reloj.');
        const row = result[0];
        return respond({ lists: row.selection.lists, total: row.selection.episodes.length, updatedAt: row.updated_at, lastSyncAt: row.last_sync_at });
      }
      if (method === 'PUT') {
        const selection = normalizeSelection(await body(req));
        const result = await db(channels({ ...query, select: 'updated_at' }), 'PATCH', { selection, updated_at: new Date().toISOString(), last_sync_at: null }, true);
        if (!result.length) throw new HttpError(401, 'Vuelve a vincular el reloj.');
        return respond({ total: selection.episodes.length, updatedAt: result[0].updated_at });
      }
      await db(channels(query), 'DELETE');
      return respond({ ok: true });
    }
    if (action === 'watch' && ['GET', 'POST'].includes(method)) {
      const query = await verify(req, 'watch_hash');
      const result = await db(channels({ ...query, select: 'owner_hash,selection' }));
      if (!result.length) throw new HttpError(401, 'Vuelve a vincular el reloj.');
      if (!result[0].owner_hash) return respond({ paired: false });
      const selection = result[0].selection;
      if (method === 'GET') return respond({ paired: true, ...selection });
      const revision = new URL(req.url).searchParams.get('revision');
      if (!revision || revision !== selection.revision) throw new HttpError(409, 'Hay una selección nueva pendiente.');
      // Condition the update on the same stored revision to avoid acknowledging a newer send.
      await db(channels({ ...query, 'selection->>revision': `eq.${revision}` }), 'PATCH', { last_sync_at: new Date().toISOString() });
      return respond({ ok: true });
    }
    return respond({ error: 'Acción no disponible.' }, 404);
  } catch (error) {
    if (error instanceof HttpError) return respond({ error: error.message }, error.status);
    return respond({ error: 'No se pudo conectar con la sincronización.' }, 502);
  }
});
