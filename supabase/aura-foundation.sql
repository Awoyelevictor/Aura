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
grant select on public.aura_devices to authenticated;
grant insert (
  user_id, device_hash, account_hash, manufacturer, model, android_version,
  app_version, display_name, device, android_sdk, android_release, version_code,
  version_name, build_type, locale, time_zone, launches
) on public.aura_devices to authenticated;
grant update (
  user_id, device_hash, account_hash, manufacturer, model, android_version,
  app_version, display_name, device, android_sdk, android_release, version_code,
  version_name, build_type, locale, time_zone, launches
) on public.aura_devices to authenticated;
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


-- AURA device registry extensions and server-only blocklist RPC.
alter table public.aura_devices
  add column if not exists device_hash text,
  add column if not exists account_hash text,
  add column if not exists blocked boolean not null default false,
  add column if not exists blocked_message text,
  add column if not exists display_name text,
  add column if not exists device text,
  add column if not exists android_sdk integer,
  add column if not exists android_release text,
  add column if not exists version_code bigint,
  add column if not exists version_name text,
  add column if not exists build_type text,
  add column if not exists locale text,
  add column if not exists time_zone text,
  add column if not exists launches bigint not null default 0;

alter table public.aura_devices drop constraint if exists aura_devices_device_hash_key;

create unique index if not exists aura_devices_user_device_hash_idx
  on public.aura_devices(user_id, device_hash);

create table if not exists public.aura_blocklist (
  block_key text primary key,
  message text,
  created_at timestamptz not null default now()
);
alter table public.aura_blocklist enable row level security;
revoke all on public.aura_blocklist from anon, authenticated;

create or replace function public.aura_check_device_block(
  p_device_hash text,
  p_account_hash text
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_message text;
  v_uid uuid := auth.uid();
begin
  if v_uid is null then
    raise exception 'Authentication required' using errcode = '28000';
  end if;
  select b.message into v_message
  from public.aura_blocklist b
  where b.block_key in (nullif(p_device_hash, ''), nullif(p_account_hash, ''))
  limit 1;
  if v_message is not null then
    return jsonb_build_object('blocked', true, 'message', v_message);
  end if;
  select d.blocked_message into v_message
  from public.aura_devices d
  where d.user_id = v_uid and d.blocked = true
  limit 1;
  if v_message is not null then
    return jsonb_build_object('blocked', true, 'message', v_message);
  end if;
  return jsonb_build_object('blocked', false, 'message', null);
end;
$$;
revoke all on function public.aura_check_device_block(text, text) from public, anon;
grant execute on function public.aura_check_device_block(text, text) to authenticated;

-- Privacy-scoped diagnostic events: users may insert their own rows, never read other rows.
create table if not exists public.aura_telemetry (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  event_name text not null check (length(event_name) <= 64),
  payload jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);
alter table public.aura_telemetry enable row level security;
drop policy if exists "AURA anonymous sessions insert own telemetry" on public.aura_telemetry;
create policy "AURA anonymous sessions insert own telemetry"
  on public.aura_telemetry for insert to authenticated
  with check ((select auth.uid()) = user_id);
grant insert on public.aura_telemetry to authenticated;


grant usage, select on sequence public.aura_telemetry_id_seq to authenticated;

create or replace function private.touch_aura_device_last_seen()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  new.last_seen = now();
  return new;
end;
$$;
revoke all on function private.touch_aura_device_last_seen() from public, anon, authenticated;
drop trigger if exists aura_devices_touch_last_seen on public.aura_devices;
create trigger aura_devices_touch_last_seen
  before update on public.aura_devices
  for each row execute function private.touch_aura_device_last_seen();


drop policy if exists "AURA blocklist is server-only" on public.aura_blocklist;
create policy "AURA blocklist is server-only"
  on public.aura_blocklist for all to anon, authenticated
  using (false)
  with check (false);
create index if not exists aura_telemetry_user_id_idx
  on public.aura_telemetry(user_id);
