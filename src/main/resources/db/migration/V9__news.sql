-- 앱이 알림으로 보여줄 소식. 30일이 지나면 지운다. 받는 사람을 함께 적어 두고, 학생의 정보는 저장하지 않는다.
create table news (
    id          uuid primary key default uuidv7(),
    school_id   uuid        not null default current_school_id() references school (id),
    kind        text        not null,
    actor_id    uuid        not null, -- 이 일을 한 계정. 본인에게는 알리지 않는다.
    to_teachers boolean     not null default false, -- 모든 교사와 관리자
    to_admins   boolean     not null default false,
    to_students boolean     not null default false, -- 모든 학생
    teacher_ids uuid[]      not null default '{}',
    classes     text[]      not null default '{}', -- '1-2', 학년 전체는 '1'
    detail      jsonb       not null,
    created_at  timestamptz not null default now(),
    foreign key (school_id, actor_id) references account (school_id, id)
);
create index news_recent_idx on news (school_id, created_at desc);

grant select, insert, delete on news to uranus_app;
alter table news enable row level security;
create policy school_scope on news using (school_id = current_school_id());
