-- API 키의 하루 호출 수(서울 시각). 1분 제한도 같은 행에서 세므로 서버가 여러 대여도 함께 센다.
create table api_key_usage (
    key_id       uuid        not null references api_key (id) on delete cascade,
    day          date        not null,
    calls        integer     not null,
    minute       timestamptz not null, -- 마지막으로 호출한 분
    minute_calls integer     not null,
    primary key (key_id, day)
);

grant select, insert, update, delete on api_key_usage to uranus_app;
alter table api_key_usage enable row level security;

-- 볼 수 있는 키의 호출 수만 보인다.
create policy api_key_usage_scope on api_key_usage
    using (exists (select from api_key k where k.id = key_id));
