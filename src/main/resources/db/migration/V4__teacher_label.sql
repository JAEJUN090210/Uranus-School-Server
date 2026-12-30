-- 동명이인을 구별하는 표시. 예: 김민수(수학)
alter table teacher add column label text check (label <> '');
