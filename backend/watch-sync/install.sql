create table if not exists public.podcast_watch_channels (
  watch_hash text primary key,
  pair_hash text unique,
  owner_hash text unique,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  last_sync_at timestamptz,
  selection jsonb not null default '{"revision":"empty","lists":[],"episodes":[]}'::jsonb,
  constraint podcast_watch_link_state check ((pair_hash is null) <> (owner_hash is null)),
  constraint podcast_watch_payload_limit check (octet_length(selection::text) <= 40000)
);

alter table public.podcast_watch_channels enable row level security;
revoke all on public.podcast_watch_channels from public, anon, authenticated;
grant select, insert, update, delete on public.podcast_watch_channels to service_role;

create index if not exists podcast_watch_expiring on public.podcast_watch_channels (created_at) where owner_hash is null;

create table if not exists public.podcast_watch_pair_limits (
  fingerprint text not null,
  period timestamp with time zone not null,
  requests integer not null,
  primary key (fingerprint, period)
);
alter table public.podcast_watch_pair_limits enable row level security;
revoke all on public.podcast_watch_pair_limits from public, anon, authenticated;
grant select, insert, update, delete on public.podcast_watch_pair_limits to service_role;

create or replace function public.podcast_watch_pair_allowed(p_fingerprint text)
returns boolean language plpgsql security invoker set search_path = pg_catalog, public as $$
declare
  attempts integer;
  bucket timestamptz := date_bin('10 minutes', now(), '2026-01-01'::timestamptz);
begin
  insert into public.podcast_watch_pair_limits as limits (fingerprint, period, requests)
    values (p_fingerprint, bucket, 1)
    on conflict (fingerprint, period) do update set requests = limits.requests + 1
    returning requests into attempts;
  if attempts = 1 then
    delete from public.podcast_watch_pair_limits where period < bucket - interval '30 minutes';
    delete from public.podcast_watch_channels where owner_hash is null and created_at < now() - interval '30 minutes';
  end if;
  return attempts <= 12;
end;
$$;
revoke all on function public.podcast_watch_pair_allowed(text) from public, anon, authenticated;
grant execute on function public.podcast_watch_pair_allowed(text) to service_role;
