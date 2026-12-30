-- 앱이 사용하는 역할. 테이블 소유자가 아니므로 행 보안(RLS)을 우회할 수 없다.
do $$
begin
    if not exists (select from pg_roles where rolname = 'uranus_app') then
        create role uranus_app nologin;
    end if;
end
$$;
grant uranus_app to current_user;
grant usage on schema public to uranus_app;

-- 트랜잭션마다 앱이 지정하는 접근 범위. 지정하지 않으면 어떤 행도 보이지 않는다.
create function current_school_id() returns uuid
    language sql stable
    return nullif(current_setting('app.school_id', true), '')::uuid;

create function is_platform_scope() returns boolean
    language sql stable
    return coalesce(current_setting('app.platform', true), '') = 'on';

create table school (
    id         uuid primary key default uuidv7(),
    name       text        not null,
    code       text        not null unique,
    created_at timestamptz not null default now()
);

create table account (
    id                   uuid primary key default uuidv7(),
    school_id            uuid references school (id),
    role                 text        not null check (role in ('OPERATOR', 'SCHOOL_ADMIN', 'TEACHER')),
    login_id             text        not null check (login_id = lower(login_id)),
    name                 text        not null,
    password_hash        text        not null,
    must_change_password boolean     not null default true,
    active               boolean     not null default true,
    failed_attempts      integer     not null default 0,
    locked_until         timestamptz,
    created_at           timestamptz not null default now(),
    unique nulls not distinct (school_id, login_id),
    check ((role = 'OPERATOR') = (school_id is null))
);

-- 로그인 한 번에 한 행. 갱신 토큰은 해시만 저장한다.
create table auth_session (
    id         uuid primary key default uuidv7(),
    account_id uuid        not null references account (id),
    school_id  uuid references school (id),
    token_hash text        not null,
    expires_at timestamptz not null,
    created_at timestamptz not null default now()
);
create index auth_session_account_idx on auth_session (account_id);

grant select, insert, update on school, account to uranus_app;
grant select, insert, update, delete on auth_session to uranus_app;

alter table school enable row level security;
alter table account enable row level security;
alter table auth_session enable row level security;

create policy school_scope on school
    using (id = current_school_id() or is_platform_scope());

-- 플랫폼 범위에서도 학교 소속 계정은 보이지 않는다.
create policy account_scope on account
    using (school_id = current_school_id() or (is_platform_scope() and role = 'OPERATOR'));

create policy auth_session_scope on auth_session
    using (school_id = current_school_id() or is_platform_scope());
