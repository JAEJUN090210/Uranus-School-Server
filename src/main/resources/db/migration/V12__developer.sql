-- 개발자 포털. 개발자는 학교에 속하지 않고, 키 하나는 학교 한 곳의 조회에만 쓴다.
create function current_developer_id() returns uuid
    language sql stable
    return nullif(current_setting('app.developer_id', true), '')::uuid;

-- GitHub 계정으로 가입한다. 아이디는 바뀔 수 있으므로 번호로 찾는다.
create table developer (
    id           uuid primary key default uuidv7(),
    github_id    bigint      not null unique,
    github_login text        not null,
    name         text        not null,
    blocked_at   timestamptz, -- 운영자가 제한하면 모든 키가 막힌다.
    block_reason text,
    created_at   timestamptz not null default now(),
    check ((blocked_at is null) = (block_reason is null))
);

-- 로그인 한 번에 한 행. 갱신 토큰은 해시만 저장한다.
create table developer_session (
    id           uuid primary key default uuidv7(),
    developer_id uuid        not null references developer (id),
    token_hash   text        not null,
    expires_at   timestamptz not null,
    created_at   timestamptz not null default now()
);
create index developer_session_developer_idx on developer_session (developer_id);

-- 학생 앱과 같은 조회는 모든 키가 할 수 있다. permissions에는 학교 관리자가 승인한 것만 있다.
create table api_key (
    id                   uuid primary key default uuidv7(),
    developer_id         uuid        not null references developer (id),
    school_id            uuid        not null references school (id),
    name                 text        not null check (name <> ''),
    secret_hash          text        not null unique,
    secret_hint          text        not null, -- 키의 끝 네 글자
    permissions          text[]      not null default '{}',
    school_stopped_at    timestamptz,
    school_stop_reason   text,
    operator_stopped_at  timestamptz,
    operator_stop_reason text,
    created_at           timestamptz not null default now(),
    unique (school_id, id)
);
create index api_key_developer_idx on api_key (developer_id);

create table api_key_request (
    id          uuid primary key default uuidv7(),
    school_id   uuid        not null,
    key_id      uuid        not null,
    permissions text[]      not null check (cardinality(permissions) > 0),
    purpose     text        not null check (purpose <> ''),
    status      text        not null default 'PENDING' check (status in ('PENDING', 'APPROVED', 'REJECTED')),
    reason      text, -- 거절한 이유
    decided_by  uuid,
    decided_at  timestamptz,
    created_at  timestamptz not null default now(),
    foreign key (school_id, key_id) references api_key (school_id, id) on delete cascade,
    foreign key (school_id, decided_by) references account (school_id, id),
    check ((status = 'PENDING') = (decided_at is null))
);
create index api_key_request_key_idx on api_key_request (key_id, created_at desc);
create unique index api_key_request_pending_idx on api_key_request (key_id) where status = 'PENDING';

grant select, insert, update on developer to uranus_app;
grant select, insert, update, delete on developer_session, api_key, api_key_request to uranus_app;

alter table developer enable row level security;
alter table developer_session enable row level security;
alter table api_key enable row level security;
alter table api_key_request enable row level security;

create policy api_key_scope on api_key
    using (school_id = current_school_id() or developer_id = current_developer_id() or is_platform_scope());

create policy api_key_request_scope on api_key_request
    using (school_id = current_school_id() or is_platform_scope()
        or exists (select from api_key k where k.id = key_id and k.developer_id = current_developer_id()));

create policy developer_scope on developer
    using (id = current_developer_id() or is_platform_scope());

-- 학교는 자기 학교의 키를 가진 개발자를, 개발자는 자기 키의 학교를 볼 수만 있다.
create policy developer_of_school on developer for select
    using (exists (select from api_key k where k.developer_id = developer.id and k.school_id = current_school_id()));

create policy school_of_developer on school for select
    using (exists (select from api_key k where k.school_id = school.id and k.developer_id = current_developer_id()));

create policy developer_session_scope on developer_session
    using (is_platform_scope());
