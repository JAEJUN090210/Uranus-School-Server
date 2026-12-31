-- 보강: 정한 날짜의 빈 시간에 수업을 한 번 더 한다. 공개한 시간표는 바꾸지 않는다.
alter table school_class add unique (school_id, id);

create table makeup (
    id         uuid primary key default uuidv7(),
    school_id  uuid        not null default current_school_id(),
    date       date        not null,
    period     integer     not null check (period > 0),
    length     integer     not null check (length > 0),
    class_id   uuid        not null,
    subject_id uuid        not null,
    teacher_id uuid        not null,
    room_id    uuid, -- 비어 있으면 교실을 정하지 않았다.
    reason     text check (reason <> ''),
    created_at timestamptz not null default now(),
    foreign key (school_id, class_id) references school_class (school_id, id),
    foreign key (school_id, subject_id) references subject (school_id, id),
    foreign key (school_id, teacher_id) references teacher (school_id, id),
    foreign key (school_id, room_id) references room (school_id, id)
);
create index makeup_date_idx on makeup (school_id, date);
create index makeup_class_idx on makeup (class_id);
create index makeup_subject_idx on makeup (subject_id);
create index makeup_teacher_idx on makeup (teacher_id);
create index makeup_room_idx on makeup (room_id);

grant select, insert, update, delete on makeup to uranus_app;
alter table makeup enable row level security;
create policy school_scope on makeup using (school_id = current_school_id());
