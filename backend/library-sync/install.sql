create table if not exists public.podcast_shared_libraries (
  key_hash text primary key check (key_hash ~ '^[a-f0-9]{64}$'),
  revision integer not null default 1 check (revision > 0),
  updated_at timestamptz not null default now(),
  snapshot jsonb not null,
  constraint podcast_shared_library_size check (octet_length(snapshot::text) <= 2100000)
);

alter table public.podcast_shared_libraries enable row level security;
revoke all on public.podcast_shared_libraries from public, anon, authenticated;
grant select, insert, update, delete on public.podcast_shared_libraries to service_role;
