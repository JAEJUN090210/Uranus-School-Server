-- 교체: 같은 학급을 가르치는 두 교사가 정한 날짜의 수업 자리를 서로 바꾼다. 공개한 시간표는 바꾸지 않는다.
create table swap (
    id                 uuid primary key default uuidv7(),
    school_id          uuid        not null default current_school_id(),
    status             text        not null default 'PEER_PENDING'
        check (status in ('PEER_PENDING', 'ADMIN_PENDING', 'APPLIED', 'REJECTED', 'RETURNED', 'CANCELLED')),
    requester_id       uuid        not null,
    requester_block_id uuid        not null,
    requester_date     date        not null,
    peer_id            uuid        not null,
    peer_block_id      uuid        not null,
    peer_date          date        not null,
    reason             text        not null check (reason <> ''),
    note               text check (note <> ''), -- 거절, 반려, 취소한 이유
    expires_at         timestamptz not null,    -- 두 수업 중 먼저 하는 수업의 시작 시각
    created_at         timestamptz not null default now(),
    foreign key (school_id, requester_id) references teacher (school_id, id),
    foreign key (school_id, requester_block_id) references timetable_block (school_id, id) on delete cascade,
    foreign key (school_id, peer_id) references teacher (school_id, id),
    foreign key (school_id, peer_block_id) references timetable_block (school_id, id) on delete cascade,
    check (requester_id <> peer_id)
);
create index swap_requester_idx on swap (requester_id);
create index swap_peer_idx on swap (peer_id);
create index swap_created_idx on swap (school_id, created_at desc);
-- 수업 하나는 한 번만 옮길 수 있다.
create unique index swap_requester_applied_idx on swap (requester_block_id, requester_date) where status = 'APPLIED';
create unique index swap_peer_applied_idx on swap (peer_block_id, peer_date) where status = 'APPLIED';

grant select, insert, update, delete on swap to uranus_app;
alter table swap enable row level security;
create policy school_scope on swap using (school_id = current_school_id());

-- 그 날 적용되는 시간표
create function applied_timetable(on_date date) returns uuid
    language sql stable
    return (select t.id
            from term join timetable t on t.term_id = term.id
            where on_date between term.starts_on and term.ends_on and t.effective_from <= on_date
            order by t.effective_from desc limit 1);

-- 반영된 교체로 옮긴 수업. original_date의 수업을 date와 period에 한다.
create view applied_move with (security_invoker = true) as
select s.requester_block_id as block_id, s.requester_date as original_date, s.peer_date as date, b.period
from swap s join timetable_block b on b.id = s.peer_block_id
where s.status = 'APPLIED'
union all
select s.peer_block_id, s.peer_date, s.requester_date, b.period
from swap s join timetable_block b on b.id = s.requester_block_id
where s.status = 'APPLIED';
grant select on applied_move to uranus_app;
