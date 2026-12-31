-- 푸시 알림을 받을 기기. 학생은 반만, 교사는 로그인만 연결하고 누구의 기기인지 알 수 있는 다른 정보는 저장하지 않는다.
create table push_device (
    address    text primary key, -- Firebase 설치 ID
    school_id  uuid        not null references school (id),
    session_id uuid references auth_session (id) on delete cascade, -- 교사. 로그아웃하면 함께 지워진다.
    grade      integer check (grade between 1 and 6), -- 학생
    number     integer check (number > 0),
    timetable  boolean     not null, -- 시간표 변경 알림을 받는지
    notice     boolean     not null,
    seen_at    timestamptz not null default now(), -- 앱을 마지막으로 연 때
    check ((session_id is null) = (grade is not null)),
    check ((grade is null) = (number is null)),
    check (timetable or notice)
);
create index push_device_school_idx on push_device (school_id);
create index push_device_session_idx on push_device (session_id);
create index push_device_seen_idx on push_device (seen_at);

-- 아직 보내지 않은 소식. 플랫폼 범위에는 어느 학교의 어떤 소식인지만 보이고 내용은 보이지 않는다.
create table push_queue (
    news_id    uuid primary key references news (id) on delete cascade,
    school_id  uuid        not null default current_school_id() references school (id),
    created_at timestamptz not null default now()
);
create index push_queue_order_idx on push_queue (created_at);

grant select, insert, update, delete on push_device, push_queue to uranus_app;
alter table push_device enable row level security;
alter table push_queue enable row level security;

-- 기기는 다른 학교로 옮겨 갈 수 있으므로 등록은 플랫폼 범위에서 한다.
create policy push_device_scope on push_device
    using (school_id = current_school_id() or is_platform_scope());
create policy push_queue_scope on push_queue
    using (school_id = current_school_id() or is_platform_scope());
