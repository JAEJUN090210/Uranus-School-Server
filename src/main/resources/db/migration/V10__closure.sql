-- 수업 삭제: 휴일이거나 다른 활동을 하는 시간에는 수업을 하지 않는다. 공개한 시간표는 바꾸지 않는다.
-- 시간표가 아니라 날짜와 교시에 붙으므로 다른 시간표를 공개해도 남는다.
create table closure (
    id           uuid primary key default uuidv7(),
    school_id    uuid        not null default current_school_id() references school (id),
    date         date        not null,
    first_period integer check (first_period > 0), -- 하루 전체면 둘 다 비어 있다.
    last_period  integer,
    whole_school boolean     not null,
    reason       text        not null check (reason <> ''),
    created_at   timestamptz not null default now(),
    unique (school_id, id),
    check ((first_period is null) = (last_period is null)),
    check (last_period >= first_period)
);
create index closure_date_idx on closure (school_id, date);

-- number가 비어 있으면 그 학년 전체이다.
create table closure_target (
    school_id  uuid    not null default current_school_id(),
    closure_id uuid    not null,
    grade      integer not null check (grade between 1 and 6),
    number     integer check (number > 0),
    unique nulls not distinct (closure_id, grade, number),
    foreign key (school_id, closure_id) references closure (school_id, id) on delete cascade
);

do $$
declare
    name text;
begin
    foreach name in array array ['closure', 'closure_target']
    loop
        execute format('grant select, insert, update, delete on %I to uranus_app', name);
        execute format('alter table %I enable row level security', name);
        execute format('create policy school_scope on %I using (school_id = current_school_id())', name);
    end loop;
end
$$;

-- 수업하지 않는 시간. grade가 비어 있으면 학교 전체, number가 비어 있으면 그 학년 전체이다.
create view closed_time with (security_invoker = true) as
select c.date, coalesce(c.first_period, 1) as first_period, coalesce(c.last_period, 100) as last_period,
       t.grade, t.number, c.reason
from closure c left join closure_target t on t.closure_id = c.id;
grant select on closed_time to uranus_app;
