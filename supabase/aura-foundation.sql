-- AURA Supabase foundation
-- Applied to project essfubnjtcebjsttpijv.
-- Anonymous device sessions are allowed for the no-verification owner experience.
-- Any non-anonymous email account remains restricted to awoyeleemma1@gmail.com.

create schema if not exists private;
revoke all on schema private from public, anon, authenticated;

create or replace function private.enforce_aura_email_allowlist()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if coalesce(new.is_anonymous, false) then
    return new;
  end if;
  if lower(coalesce(new.email, '')) <> 'awoyeleemma1@gmail.com' then
    raise exception 'This AURA project is private. This email is not authorised.'
      using errcode = '42501';
  end if;
  return new;
end;
$$;

revoke all on function private.enforce_aura_email_allowlist() from public, anon, authenticated;
drop trigger if exists aura_email_allowlist on auth.users;
create trigger aura_email_allowlist
  before insert or update of email on auth.users
  for each row execute function private.enforce_aura_email_allowlist();

create table if not exists public.aura_profiles (
  user_id uuid primary key references auth.users(id) on delete cascade,
  email text,
  display_name text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint aura_profiles_email_check
    check (email is null or lower(email) = 'awoyeleemma1@gmail.com')
);
alter table public.aura_profiles alter column email drop not null;
alter table public.aura_profiles drop constraint if exists aura_profiles_email_check;
alter table public.aura_profiles
  add constraint aura_profiles_email_check
  check (email is null or lower(email) = 'awoyeleemma1@gmail.com');

create table if not exists public.aura_devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_hash text not null unique,
  manufacturer text,
  model text,
  android_version text,
  app_version text,
  first_seen timestamptz not null default now(),
  last_seen timestamptz not null default now()
);
create index if not exists aura_devices_user_id_idx on public.aura_devices (user_id);

create table if not exists public.aura_app_config (
  config_key text primary key,
  config_value jsonb not null,
  updated_at timestamptz not null default now()
);

alter table public.aura_profiles enable row level security;
alter table public.aura_devices enable row level security;
alter table public.aura_app_config enable row level security;

drop policy if exists "AURA user reads own profile" on public.aura_profiles;
create policy "AURA user reads own profile"
  on public.aura_profiles for select to authenticated
  using ((select auth.uid()) = user_id);
drop policy if exists "AURA user updates own profile" on public.aura_profiles;
create policy "AURA user updates own profile"
  on public.aura_profiles for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id and (email is null or lower(email) = 'awoyeleemma1@gmail.com'));

drop policy if exists "AURA user reads own devices" on public.aura_devices;
create policy "AURA user reads own devices"
  on public.aura_devices for select to authenticated
  using ((select auth.uid()) = user_id);
drop policy if exists "AURA user registers own devices" on public.aura_devices;
create policy "AURA user registers own devices"
  on public.aura_devices for insert to authenticated
  with check ((select auth.uid()) = user_id);
drop policy if exists "AURA user updates own devices" on public.aura_devices;
create policy "AURA user updates own devices"
  on public.aura_devices for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);

drop policy if exists "AURA signed-in user reads app config" on public.aura_app_config;
create policy "AURA signed-in user reads app config"
  on public.aura_app_config for select to authenticated
  using (true);

grant select, update on public.aura_profiles to authenticated;
grant select, insert, update on public.aura_devices to authenticated;
grant select on public.aura_app_config to authenticated;

create or replace function private.create_aura_profile()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  insert into public.aura_profiles (user_id, email)
  values (new.id, case when new.is_anonymous then null else lower(new.email) end)
  on conflict (user_id) do update set email = excluded.email;
  return new;
end;
$$;
revoke all on function private.create_aura_profile() from public, anon, authenticated;
drop trigger if exists aura_create_profile on auth.users;
create trigger aura_create_profile
  after insert on auth.users
  for each row execute function private.create_aura_profile();

insert into public.aura_app_config (config_key, config_value) values
  ('kill_switch_enabled', 'false'::jsonb),
  ('kill_switch_message', '"AURA is temporarily unavailable. Please check back soon."'::jsonb),
  ('min_supported_version_code', '0'::jsonb),
  ('latest_version_code', '0'::jsonb),
  ('latest_version_name', '""'::jsonb),
  ('release_notes', '""'::jsonb),
  ('update_url', '""'::jsonb),
  ('apk_url', '""'::jsonb)
on conflict (config_key) do nothing;
