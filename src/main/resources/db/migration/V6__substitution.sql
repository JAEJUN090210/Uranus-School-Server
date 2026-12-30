-- 보강: 정한 날짜의 수업 하나에서 담당 교사 대신 다른 교사가 수업한다. 공개한 시간표는 바꾸지 않는다.
alter table timetable_block add unique (school_id, id);

create table substitution (
    id            uuid primary key default uuidv7(),
    school_id     uuid        not null default current_school_id(),
    block_id      uuid        not null,
    date          date        not null,
    teacher_id    uuid        not null, -- 원래 담당 교사
    substitute_id uuid        not null,
    reason        text check (reason <> ''),
    created_at    timestamptz not null default now(),
    unique (block_id, date, teacher_id),
    foreign key (school_id, block_id) references timetable_block (school_id, id) on delete cascade,
    foreign key (school_id, teacher_id) references teacher (school_id, id),
    foreign key (school_id, substitute_id) references teacher (school_id, id),
    check (teacher_id <> substitute_id)
);
create index substitution_date_idx on substitution (school_id, date);
create index substitution_teacher_idx on substitution (teacher_id);
create index substitution_substitute_idx on substitution (substitute_id);

grant select, insert, update, delete on substitution to uranus_app;
alter table substitution enable row level security;
create policy school_scope on substitution using (school_id = current_school_id());
