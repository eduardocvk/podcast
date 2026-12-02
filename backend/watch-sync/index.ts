const allowedOrigins = new Set(['https://eduardocvk.github.io', 'https://podcast.local']);
const headers = {
  'Access-Control-Allow-Methods': 'GET, POST, PUT, DELETE, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type, X-Podcast-Key, X-Podcast-Library',
  'Content-Type': 'application/json',
  'Cache-Control': 'no-store',
  'Vary': 'Origin',
};
const env = (name: string) => Deno.env.get(name) ?? '';
const api = () => `${env('SUPABASE_URL')}/rest/v1`;
const tokenPattern = /^[a-f0-9]{64}$/;
const idPattern = /^[a-f0-9]{32}$/;
const codePattern = /^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{10}$/;
const libraryCodePattern = /^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{26}$/;
const emptySelection = { revision: 'empty', lists: [], episodes: [] };

class HttpError extends Error {
  constructor(public status: number, message: string) { super(message); }
}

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

async function normalizeSelection(data: any) {
  if (!Array.isArray(data?.lists) || data.lists.length > 3 || !Array.isArray(data?.episodes) || data.episodes.length > 12) throw new HttpError(400, 'Puedes enviar hasta tres listas y doce episodios.');
  const ids = new Set<string>();
  const episodes = await Promise.all(data.episodes.map(async (episode: any) => {
    if (!idPattern.test(episode?.id) || ids.has(episode.id) || !['mp3', 'm4a', 'wav'].includes(episode.format)) throw new HttpError(400, 'Hay un episodio no válido.');
    ids.add(episode.id);
    let url: URL;
    try { url = new URL(episode.url); }
    catch { throw new HttpError(400, 'La dirección del audio no es válida.'); }
    const host = url.hostname;
    if (url.protocol !== 'https:' || url.username || url.password || url.port || url.href.length > 1500 || !host.includes('.') || /^\d+(\.\d+){3}$/.test(host) || /\.(localhost|local|internal|test|invalid|example|lan|home)$/.test(host)) throw new HttpError(400, 'Para Garmin, el audio debe tener una dirección pública HTTPS.');
    const publisherUrl = url.href;
    let artwork = '';
    if (episode.artwork) {
      try {
        const image = new URL(episode.artwork);
        if (image.protocol === 'https:' && !image.username && !image.password && !image.port && image.href.length <= 1500 &&
            image.hostname.includes('.') && !/^\d+(\.\d+){3}$/.test(image.hostname) &&
            !/\.(localhost|local|internal|test|invalid|example|lan|home)$/.test(image.hostname)) artwork = image.href;
      } catch { /* Missing or invalid artwork does not block audio. */ }
    }
    const item = { id: episode.id, title: normalizedText(episode.title, 90), podcast: normalizedText(episode.podcast, 65), url: publisherUrl, format: episode.format, ...(artwork ? { artwork } : {}) };
    if (episode.key === undefined) return item;
    let parts: unknown;
    if (typeof episode.key === 'string' && episode.key.length <= 12000) {
      try { parts = JSON.parse(episode.key); } catch { /* Handled below. */ }
    }
    if (!Array.isArray(parts) || parts.length !== 2 ||
        typeof parts[0] !== 'string' || typeof parts[1] !== 'string' || !parts[1] || parts[1].length > 2048 ||
        (await hash(episode.key)).slice(0, 32) !== episode.id) throw new HttpError(400, 'La identidad del episodio no es válida.');
    return { ...item, key: episode.key, episodeId: parts[1], date: typeof episode.date === 'string' ? episode.date.slice(0, 40) : '', mime: typeof episode.mime === 'string' ? episode.mime.slice(0, 80) : '' };
  }));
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

// A shared library code authorizes all devices in that library to use the same
// watch channel. The raw code and owner token are never stored in the library.
async function libraryHashFor(req: Request) {
  const code = req.headers.get('X-Podcast-Library');
  if (code === null) return null;
  if (!libraryCodePattern.test(code)) throw new HttpError(400, 'El código de biblioteca no es válido.');
  const value = await hash(code);
  if (!(await db(libraryPath(value))).length) throw new HttpError(404, 'La biblioteca compartida ya no está disponible.');
  return value;
}

async function ownerQuery(req: Request) {
  const libraryHash = await libraryHashFor(req);
  if (!libraryHash) return await verify(req, 'owner_hash');
  const [shared] = await db(channels({ 'selection->>libraryHash': `eq.${libraryHash}`, owner_hash: 'not.is.null',
    select: 'watch_hash', order: 'updated_at.desc', limit: '1' }));
  if (shared) return { watch_hash: `eq.${shared.watch_hash}` };
  const key = req.headers.get('X-Podcast-Key') ?? '';
  if (!tokenPattern.test(key)) throw new HttpError(404, 'Esta biblioteca aún no tiene un reloj vinculado.');
  const owner = await verify(req, 'owner_hash');
  for (let attempt = 0; attempt < 3; attempt++) {
    const [row] = await db(channels({ ...owner, select: 'watch_hash,selection' }));
    if (!row) throw new HttpError(401, 'Vuelve a vincular el reloj.');
    if (row.selection.libraryHash && row.selection.libraryHash !== libraryHash) throw new HttpError(409, 'El reloj está vinculado a otra biblioteca compartida.');
    const selection = { ...row.selection, libraryHash, progressLink: row.selection.progressLink || crypto.randomUUID() };
    const [saved] = await db(channels({ ...owner, 'selection->>revision': `eq.${row.selection.revision}`,
      'selection->>libraryHash': row.selection.libraryHash ? `eq.${libraryHash}` : 'is.null', select: 'watch_hash' }), 'PATCH', { selection }, true);
    if (saved) return { watch_hash: `eq.${saved.watch_hash}` };
  }
  throw new HttpError(409, 'Hay cambios de otro dispositivo. Vuelve a intentarlo.');
}

async function pairLimit(req: Request) {
  const ip = req.headers.get('x-forwarded-for')?.split(',')[0].trim() || 'unknown';
  const fingerprint = await hash(`${env('SUPABASE_SERVICE_ROLE_KEY')}:${ip}`);
  if (!await db('rpc/podcast_watch_pair_allowed', 'POST', { p_fingerprint: fingerprint })) throw new HttpError(429, 'Demasiados intentos. Espera unos minutos.');
}

function libraryPath(keyHash: string, revision?: number) {
  return `podcast_shared_libraries?${new URLSearchParams({
    key_hash: `eq.${keyHash}`,
    ...(revision === undefined ? { select: 'revision,snapshot' } : { revision: `eq.${revision}`, select: 'revision' }),
  })}`;
}

function publicSelection(selection: any) {
  return { revision: selection.revision, lists: selection.lists, episodes: selection.episodes.map(
    ({ id, title, podcast, url, format, artwork }: any) => ({ id, title, podcast, url, format, ...(artwork ? { artwork } : {}) }),
  ) };
}

async function ownerSelection(req: Request, query: Record<string, string>) {
  const next = await normalizeSelection(await body(req));
  const code = req.headers.get('X-Podcast-Library');
  let newHash: string | null = null;
  if (code !== null) {
    if (!libraryCodePattern.test(code)) throw new HttpError(400, 'El código de biblioteca no es válido.');
    newHash = await hash(code);
    if (!(await db(libraryPath(newHash))).length) throw new HttpError(404, 'La biblioteca compartida ya no está disponible.');
  }
  for (let attempt = 0; attempt < 3; attempt++) {
    const [row] = await db(channels({ ...query, select: 'selection,last_sync_at' }));
    if (!row) throw new HttpError(401, 'Vuelve a vincular el reloj.');
    const current = row.selection;
    const libraryHash = newHash || current.libraryHash;
    const sameLibrary = libraryHash && libraryHash === current.libraryHash;
    const ids = new Set(next.episodes.map(episode => episode.id));
    const savedEpisodes = current.previous || [];
    const candidates = row.last_sync_at ? current.episodes : [...savedEpisodes, ...current.episodes];
    const previous = sameLibrary ? [...new Map(candidates.filter((item: any) => item.key && !ids.has(item.id))
      .map((item: any) => [item.id, item])).values()].slice(0, 24) : [];
    const selection = libraryHash
      ? { ...next, libraryHash, progressLink: sameLibrary ? current.progressLink : crypto.randomUUID(), previous }
      : next;
    if (new TextEncoder().encode(JSON.stringify(selection)).byteLength > 37000) throw new HttpError(413, 'La selección es demasiado grande. Prueba con menos episodios.');
    const [saved] = await db(channels({ ...query, 'selection->>revision': `eq.${current.revision}`,
      last_sync_at: row.last_sync_at ? `eq.${row.last_sync_at}` : 'is.null', select: 'updated_at' }), 'PATCH', {
      selection, updated_at: new Date().toISOString(), last_sync_at: null,
    }, true);
    if (saved) return { total: next.episodes.length, updatedAt: saved.updated_at, progressLinked: Boolean(libraryHash) };
  }
  throw new HttpError(409, 'Hay otro envío en curso. Vuelve a intentarlo.');
}

async function exchangeProgress(selection: any, data: any) {
  const events = data?.events;
  if (!events || typeof events !== 'object' || Array.isArray(events) || Object.keys(events).length > 24) {
    throw new HttpError(400, 'El progreso del reloj no es válido.');
  }
  const link = selection.progressLink || '';
  const selected = selection.episodes.filter((episode: any) => episode.key);
  const addressable = new Map<string, any>([...(selection.previous || []), ...selected].map(item => [item.id, item]));
  const updates = new Map<string, any>();
  const accepted: string[] = [];
  if (link && data.link === link) {
    for (const [id, raw] of Object.entries(events)) {
      const event = raw as any;
      const episode = addressable.get(id);
      if (!episode) continue;
      if (!Number.isInteger(event?.position) || event.position < 0 || event.position > 2_000_000 ||
          !Number.isInteger(event.at) || event.at < 1 || event.at > Math.floor(Date.now() / 1000) + 60 ||
          typeof event.complete !== 'boolean') continue;
      const { episodeId, key, date, title, url: audio, mime, podcast } = episode;
      accepted.push(id);
      updates.set(key, { id: episodeId, key, date, title, audio, mime, podcast, position: event.complete ? 0 : event.position, complete: event.complete, updatedAt: event.at * 1000 });
    }
  }
  if (!link) return { link, progress: {}, accepted: [] };
  for (let attempt = 0; attempt < 4; attempt++) {
    const [row] = await db(libraryPath(selection.libraryHash));
    if (!row) return { link: '', progress: {}, accepted: [] };
    const history = new Map<string, any>(row.snapshot.history.map((item: any) => [item.key, item]));
    let changed = false;
    for (const [key, record] of updates) {
      const current = history.get(key);
      if (current && (current.updatedAt > record.updatedAt ||
          current.updatedAt === record.updatedAt && (current.complete || !record.complete))) continue;
      history.set(key, record);
      changed = true;
    }
    if (changed) {
      const snapshot = { ...row.snapshot, history: [...history.values()].sort((a, b) => b.updatedAt - a.updatedAt).slice(0, 250) };
      const [saved] = await db(libraryPath(selection.libraryHash, row.revision), 'PATCH', {
        snapshot, revision: row.revision + 1, updated_at: new Date().toISOString(),
      }, true);
      if (!saved) continue;
    }
    const progress = Object.fromEntries(selected.flatMap((episode: any) => {
      const entry = history.get(episode.key);
      return entry ? [[episode.id, { position: Math.floor(entry.position), complete: entry.complete, at: Math.floor(entry.updatedAt / 1000) }]] : [];
    }));
    return { link, progress, accepted };
  }
  throw new HttpError(409, 'Hay cambios de otro dispositivo. Vuelve a sincronizar.');
}

Deno.serve(async (req: Request) => {
  const origin = req.headers.get('Origin');
  const responseHeaders = { ...headers, ...(origin && allowedOrigins.has(origin) ? { 'Access-Control-Allow-Origin': origin } : {}) };
  const respond = (value: unknown, status = 200) => new Response(status === 204 ? null : JSON.stringify(value), { status, headers: responseHeaders });
  if (req.method === 'OPTIONS') return respond(null, 204);
  if (origin && !allowedOrigins.has(origin)) return respond({ error: 'Origen no autorizado.' }, 403);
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
      const libraryHash = await libraryHashFor(req);
      const ownerKey = token();
      const result = await db(channels({ pair_hash: `eq.${await hash(code)}`, owner_hash: 'is.null', created_at: `gte.${new Date(Date.now() - 900000).toISOString()}`, select: 'watch_hash' }), 'PATCH', { owner_hash: await hash(ownerKey), pair_hash: null, ...(libraryHash ? { selection: { ...emptySelection, libraryHash, progressLink: crypto.randomUUID() } } : {}) }, true);
      if (!result.length) throw new HttpError(404, 'El código ha caducado o ya se usó. Genera otro en el reloj.');
      return respond({ key: ownerKey });
    }
    if (action === 'owner' && ['GET', 'PUT', 'DELETE'].includes(method)) {
      const query = await ownerQuery(req);
      if (method === 'GET') {
        const result = await db(channels({ ...query, select: 'selection,updated_at,last_sync_at' }));
        if (!result.length) throw new HttpError(401, 'Vuelve a vincular el reloj.');
        const row = result[0];
        return respond({ lists: row.selection.lists, total: row.selection.episodes.length, updatedAt: row.updated_at, lastSyncAt: row.last_sync_at, progressLinked: Boolean(row.selection.progressLink) });
      }
      if (method === 'PUT') {
        return respond(await ownerSelection(req, query));
      }
      const libraryHash = await libraryHashFor(req);
      await db(channels(libraryHash ? { 'selection->>libraryHash': `eq.${libraryHash}` } : query), 'DELETE');
      return respond({ ok: true });
    }
    if ((action === 'watch' && ['GET', 'POST'].includes(method)) || (action === 'progress' && method === 'POST')) {
      const query = await verify(req, 'watch_hash');
      const result = await db(channels({ ...query, select: 'owner_hash,selection' }));
      if (!result.length) throw new HttpError(401, 'Vuelve a vincular el reloj.');
      if (!result[0].owner_hash) return respond({ paired: false });
      const selection = result[0].selection;
      if (action === 'progress') return respond({ paired: true, ...publicSelection(selection), ...await exchangeProgress(selection, await body(req)) });
      if (method === 'GET') return respond({ paired: true, ...publicSelection(selection) });
      const revision = new URL(req.url).searchParams.get('revision');
      if (!revision || revision !== selection.revision) throw new HttpError(409, 'Hay una selección nueva pendiente.');
      // Condition the update on the same stored revision to avoid acknowledging a newer send.
      const [confirmed] = await db(channels({ ...query, 'selection->>revision': `eq.${revision}`, select: 'last_sync_at' }), 'PATCH', { last_sync_at: new Date().toISOString() }, true);
      if (!confirmed) throw new HttpError(409, 'Hay una selección nueva pendiente.');
      return respond({ ok: true });
    }
    return respond({ error: 'Acción no disponible.' }, 404);
  } catch (error) {
    if (error instanceof HttpError) return respond({ error: error.message }, error.status);
    return respond({ error: 'No se pudo conectar con la sincronización.' }, 502);
  }
});

