create extension if not exists btree_gist;

alter table school
    add column teacher_name_visibility text not null default 'MASKED'
        check (teacher_name_visibility in ('FULL', 'MASKED', 'HIDDEN')),
    add column swap_approval text not null default 'PEER_AND_ADMIN'
        check (swap_approval in ('PEER_AND_ADMIN', 'PEER_ONLY')),
    add column max_daily_lessons integer not null default 5 check (max_daily_lessons between 1 and 10),
    add column max_consecutive_lessons integer not null default 3 check (max_consecutive_lessons between 1 and 10);

-- 외래 키 검사는 행 보안을 거치지 않는다. 다른 학교의 자료를 참조하지 못하도록 외래 키에 school_id를 함께 넣는다.
alter table account add unique (school_id, id);

create table subject (
    id         uuid primary key default uuidv7(),
    school_id  uuid not null default current_school_id() references school (id),
    name       text not null,
    short_name text not null,
    unique (school_id, name),
    unique (school_id, id)
);

create table room (
    id        uuid primary key default uuidv7(),
    school_id uuid not null default current_school_id() references school (id),
    name      text not null,
    type      text not null,
    unique (school_id, name),
    unique (school_id, id)
);

-- 시간표에 넣을 교사. 로그인 계정은 없을 수 있다.
create table teacher (
    id         uuid primary key default uuidv7(),
    school_id  uuid    not null default current_school_id() references school (id),
    name       text    not null,
    active     boolean not null default true,
    account_id uuid unique,
    unique (school_id, id),
    foreign key (school_id, account_id) references account (school_id, id)
);

create table teacher_subject (
    school_id  uuid not null default current_school_id(),
    teacher_id uuid not null,
    subject_id uuid not null,
    primary key (teacher_id, subject_id),
    foreign key (school_id, teacher_id) references teacher (school_id, id) on delete cascade,
    foreign key (school_id, subject_id) references subject (school_id, id) on delete cascade
);

create table term (
    id          uuid primary key default uuidv7(),
    school_id   uuid    not null default current_school_id() references school (id),
    school_year integer not null check (school_year between 2000 and 2100),
    semester    integer not null check (semester in (1, 2)),
    starts_on   date    not null,
    ends_on     date    not null,
    unique (school_id, school_year, semester),
    unique (school_id, id),
    check (starts_on < ends_on),
    constraint term_no_overlap exclude using gist (school_id with =, daterange(starts_on, ends_on, '[]') with &&)
);

create table term_period (
    school_id uuid    not null default current_school_id(),
    term_id   uuid    not null,
    period    integer not null check (period between 1 and 10),
    starts_at time    not null,
    ends_at   time    not null,
    primary key (term_id, period),
    foreign key (school_id, term_id) references term (school_id, id) on delete cascade,
    check (starts_at < ends_at)
);

-- 학년별, 요일별(1=월 ~ 5=금) 교시 수
create table term_grade_day (
    school_id uuid    not null default current_school_id(),
    term_id   uuid    not null,
    grade     integer not null check (grade between 1 and 6),
    day       integer not null check (day between 1 and 5),
    periods   integer not null check (periods between 0 and 10),
    primary key (term_id, grade, day),
    foreign key (school_id, term_id) references term (school_id, id) on delete cascade
);

create table school_class (
    id           uuid primary key default uuidv7(),
    school_id    uuid    not null default current_school_id(),
    term_id      uuid    not null,
    grade        integer not null check (grade between 1 and 6),
    number       integer not null check (number between 1 and 50),
    home_room_id uuid,
    unique (term_id, grade, number),
    unique (term_id, home_room_id),
    unique (term_id, id),
    foreign key (school_id, term_id) references term (school_id, id),
    foreign key (school_id, home_room_id) references room (school_id, id)
);

-- 학교 기본값과 다른 교사만 저장한다.
create table teacher_limit (
    school_id               uuid not null default current_school_id(),
    term_id                 uuid not null,
    teacher_id              uuid not null,
    max_daily_lessons       integer check (max_daily_lessons between 1 and 10),
    max_consecutive_lessons integer check (max_consecutive_lessons between 1 and 10),
    primary key (term_id, teacher_id),
    foreign key (school_id, term_id) references term (school_id, id) on delete cascade,
    foreign key (school_id, teacher_id) references teacher (school_id, id) on delete cascade
);

create table teacher_unavailable (
    school_id  uuid    not null default current_school_id(),
    term_id    uuid    not null,
    teacher_id uuid    not null,
    day        integer not null check (day between 1 and 5),
    period     integer not null check (period between 1 and 10),
    primary key (term_id, teacher_id, day, period),
    foreign key (school_id, term_id) references term (school_id, id) on delete cascade,
    foreign key (school_id, teacher_id) references teacher (school_id, id) on delete cascade
);

-- 같은 시간에 함께 움직이는 수업 단위. 학급 수업은 학급 하나와 분반 하나, 이동수업 묶음은 여러 학급과 여러 분반으로 이루어진다.
create table lesson (
    id        uuid primary key default uuidv7(),
    school_id uuid      not null default current_school_id(),
    term_id   uuid      not null,
    name      text,
    blocks    integer[] not null check (cardinality(blocks) > 0), -- 주당 시수를 나누는 방식. 예: {2,1}
    unique (term_id, id),
    unique (school_id, id),
    foreign key (school_id, term_id) references term (school_id, id)
);

create table lesson_class (
    school_id uuid not null default current_school_id(),
    term_id   uuid not null,
    lesson_id uuid not null,
    class_id  uuid not null,
    primary key (lesson_id, class_id),
    foreign key (school_id, term_id) references term (school_id, id),
    foreign key (term_id, lesson_id) references lesson (term_id, id) on delete cascade,
    foreign key (term_id, class_id) references school_class (term_id, id)
);
create index lesson_class_class_idx on lesson_class (class_id);

create table lesson_section (
    id         uuid primary key default uuidv7(),
    school_id  uuid    not null default current_school_id(),
    lesson_id  uuid    not null,
    position   integer not null,
    subject_id uuid    not null,
    room_id    uuid,
    unique (lesson_id, position),
    unique (school_id, id),
    foreign key (school_id, lesson_id) references lesson (school_id, id) on delete cascade,
    foreign key (school_id, subject_id) references subject (school_id, id),
    foreign key (school_id, room_id) references room (school_id, id)
);
create index lesson_section_subject_idx on lesson_section (subject_id);
create index lesson_section_room_idx on lesson_section (room_id);

create table lesson_section_teacher (
    school_id  uuid not null default current_school_id(),
    section_id uuid not null,
    teacher_id uuid not null,
    primary key (section_id, teacher_id),
    foreign key (school_id, section_id) references lesson_section (school_id, id) on delete cascade,
    foreign key (school_id, teacher_id) references teacher (school_id, id)
);
create index lesson_section_teacher_teacher_idx on lesson_section_teacher (teacher_id);

-- 시간을 고정한 수업. block은 lesson.blocks에서의 순서(0부터)이다.
create table lesson_fixed_slot (
    school_id uuid    not null default current_school_id(),
    lesson_id uuid    not null,
    block     integer not null check (block >= 0),
    day       integer not null check (day between 1 and 5),
    period    integer not null check (period between 1 and 10),
    primary key (lesson_id, block),
    foreign key (school_id, lesson_id) references lesson (school_id, id) on delete cascade
);

do $$
declare
    name text;
begin
    foreach name in array array ['subject', 'room', 'teacher', 'teacher_subject', 'term', 'term_period',
        'term_grade_day', 'school_class', 'teacher_limit', 'teacher_unavailable', 'lesson', 'lesson_class',
        'lesson_section', 'lesson_section_teacher', 'lesson_fixed_slot']
    loop
        execute format('grant select, insert, update, delete on %I to uranus_app', name);
        execute format('alter table %I enable row level security', name);
        execute format('create policy school_scope on %I using (school_id = current_school_id())', name);
    end loop;
end
$$;
