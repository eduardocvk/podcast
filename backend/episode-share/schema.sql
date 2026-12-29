create table public.podcast_episode_links (
  id uuid primary key default gen_random_uuid(),
  owner_hash text not null,
  episode jsonb not null check (octet_length(episode::text) <= 12000),
  created_at timestamptz not null default now()
);
alter table public.podcast_episode_links enable row level security;
revoke all on public.podcast_episode_links from public, anon, authenticated;
grant select,insert,delete on public.podcast_episode_links to service_role;
