-- 대강이나 보강의 신청. 승인하면 substitution이나 makeup을 만들고 그 id를 적는다.
alter table substitution add unique (school_id, id);
alter table makeup add unique (school_id, id);

create table change_request (
    id              uuid primary key default uuidv7(),
    school_id       uuid        not null default current_school_id(),
    kind            text        not null check (kind in ('SUBSTITUTION', 'MAKEUP')),
    status          text        not null
        check (status in ('PEER_PENDING', 'ADMIN_PENDING', 'APPLIED', 'REJECTED', 'RETURNED', 'CANCELLED')),
    requester_id    uuid        not null, -- 대강이면 빠지는 교사, 보강이면 수업할 교사
    date            date        not null, -- 대강이면 주간 시간표대로라면 수업하는 날
    reason          text        not null check (reason <> ''),
    note            text check (note <> ''), -- 거절, 반려, 취소한 이유
    expires_at      timestamptz not null, -- 수업의 시작 시각
    created_at      timestamptz not null default now(),
    -- 대강
    block_id        uuid,
    substitute_id   uuid,
    substitution_id uuid,
    -- 보강
    period          integer check (period > 0),
    length          integer check (length > 0),
    class_id        uuid,
    subject_id      uuid,
    room_id         uuid,
    makeup_id       uuid,
    foreign key (school_id, requester_id) references teacher (school_id, id),
    foreign key (school_id, block_id) references timetable_block (school_id, id) on delete cascade,
    foreign key (school_id, substitute_id) references teacher (school_id, id),
    foreign key (school_id, substitution_id) references substitution (school_id, id) on delete set null (substitution_id),
    foreign key (school_id, class_id) references school_class (school_id, id),
    foreign key (school_id, subject_id) references subject (school_id, id),
    foreign key (school_id, room_id) references room (school_id, id),
    foreign key (school_id, makeup_id) references makeup (school_id, id) on delete set null (makeup_id),
    check (requester_id <> substitute_id),
    check (case kind
               when 'SUBSTITUTION' then num_nonnulls(block_id, substitute_id) = 2
                   and num_nonnulls(period, length, class_id, subject_id, room_id, makeup_id) = 0
               else num_nonnulls(period, length, class_id, subject_id) = 4
                   and num_nonnulls(block_id, substitute_id, substitution_id) = 0 end)
);
create index change_request_created_idx on change_request (school_id, created_at desc);
create index change_request_requester_idx on change_request (requester_id);
create index change_request_substitute_idx on change_request (substitute_id);
create index change_request_block_idx on change_request (block_id);
create index change_request_substitution_idx on change_request (substitution_id);
create index change_request_makeup_idx on change_request (makeup_id);

grant select, insert, update, delete on change_request to uranus_app;
alter table change_request enable row level security;
create policy school_scope on change_request using (school_id = current_school_id());
