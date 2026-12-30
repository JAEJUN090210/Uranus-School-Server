-- 시간표 초안과 공개된 시간표. 기초 자료를 나중에 고쳐도 지난 시간표가 바뀌지 않도록 수업 내용을 복사해 둔다.
create table timetable (
    id              uuid primary key default uuidv7(),
    school_id       uuid        not null default current_school_id(),
    term_id         uuid        not null,
    name            text        not null,
    status          text        not null default 'QUEUED'
        check (status in ('QUEUED', 'RUNNING', 'DONE', 'FAILED', 'CANCELLED')),
    minutes         integer     not null check (minutes between 1 and 30),
    subject_spread  text        not null check (subject_spread in ('LOW', 'MEDIUM', 'HIGH')),
    teacher_balance text        not null check (teacher_balance in ('LOW', 'MEDIUM', 'HIGH')),
    period_variety  text        not null check (period_variety in ('LOW', 'MEDIUM', 'HIGH')),
    hard_penalty    bigint,
    soft_penalty    bigint,
    stop_requested  boolean     not null default false,
    worker          uuid,
    heartbeat_at    timestamptz,
    started_at      timestamptz,
    finished_at     timestamptz,
    created_at      timestamptz not null default now(),
    effective_from  date, -- 공개한 시간표의 적용 시작일
    unique (school_id, id),
    unique (term_id, effective_from),
    foreign key (school_id, term_id) references term (school_id, id),
    check (effective_from is null or status = 'DONE')
);
-- 자동 편성은 학교당 하나만 진행한다.
create unique index timetable_one_generation_idx on timetable (school_id) where status in ('QUEUED', 'RUNNING');

create table timetable_lesson (
    id               uuid primary key default uuidv7(),
    school_id        uuid not null default current_school_id(),
    timetable_id     uuid not null,
    source_lesson_id uuid not null, -- 원래 수업. 수업을 삭제해도 시간표는 남으므로 외래 키가 아니다.
    name             text,
    unique (timetable_id, source_lesson_id),
    unique (school_id, id),
    foreign key (school_id, timetable_id) references timetable (school_id, id) on delete cascade
);

alter table school_class add unique (school_id, id);

create table timetable_lesson_class (
    school_id uuid not null default current_school_id(),
    lesson_id uuid not null,
    class_id  uuid not null,
    primary key (lesson_id, class_id),
    foreign key (school_id, lesson_id) references timetable_lesson (school_id, id) on delete cascade,
    foreign key (school_id, class_id) references school_class (school_id, id)
);
create index timetable_lesson_class_class_idx on timetable_lesson_class (class_id);

create table timetable_section (
    id         uuid primary key default uuidv7(),
    school_id  uuid    not null default current_school_id(),
    lesson_id  uuid    not null,
    position   integer not null,
    subject_id uuid    not null,
    room_id    uuid,
    unique (lesson_id, position),
    unique (school_id, id),
    foreign key (school_id, lesson_id) references timetable_lesson (school_id, id) on delete cascade,
    foreign key (school_id, subject_id) references subject (school_id, id),
    foreign key (school_id, room_id) references room (school_id, id)
);
create index timetable_section_subject_idx on timetable_section (subject_id);
create index timetable_section_room_idx on timetable_section (room_id);

create table timetable_section_teacher (
    school_id  uuid not null default current_school_id(),
    section_id uuid not null,
    teacher_id uuid not null,
    primary key (section_id, teacher_id),
    foreign key (school_id, section_id) references timetable_section (school_id, id) on delete cascade,
    foreign key (school_id, teacher_id) references teacher (school_id, id)
);
create index timetable_section_teacher_teacher_idx on timetable_section_teacher (teacher_id);

-- 시간표에 한 번 놓이는 수업 조각. day와 period가 비어 있으면 아직 놓지 않았다.
create table timetable_block (
    id           uuid primary key default uuidv7(),
    school_id    uuid    not null default current_school_id(),
    lesson_id    uuid    not null,
    block        integer not null,
    length       integer not null check (length between 1 and 10),
    day          integer check (day between 1 and 5),
    period       integer check (period between 1 and 10),
    pinned       boolean not null default false,
    fixed_day    integer,
    fixed_period integer,
    unique (lesson_id, block),
    foreign key (school_id, lesson_id) references timetable_lesson (school_id, id) on delete cascade,
    check ((day is null) = (period is null)),
    check (not pinned or day is not null)
);

do $$
declare
    name text;
begin
    foreach name in array array ['timetable', 'timetable_lesson', 'timetable_lesson_class', 'timetable_section',
        'timetable_section_teacher', 'timetable_block']
    loop
        execute format('grant select, insert, update, delete on %I to uranus_app', name);
        execute format('alter table %I enable row level security', name);
        execute format('create policy school_scope on %I using (school_id = current_school_id())', name);
    end loop;
end
$$;

-- 편성 작업자는 모든 학교의 대기열을 확인한다. 수업 내용은 여전히 학교 범위에서만 읽을 수 있다.
create policy generation_queue on timetable
    using (is_platform_scope() and status in ('QUEUED', 'RUNNING'))
    with check (is_platform_scope());
