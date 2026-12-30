-- 앱이 언제 공개한 시간표인지 보여줄 수 있게 한다.
alter table timetable add column published_at timestamptz;
update timetable set published_at = coalesce(finished_at, created_at) where effective_from is not null;
alter table timetable add check ((effective_from is null) = (published_at is null));
create index timetable_published_idx on timetable (term_id, effective_from desc) where effective_from is not null;
