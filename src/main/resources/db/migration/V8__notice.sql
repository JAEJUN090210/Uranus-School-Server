-- 공지사항. 학급은 학기마다 새로 만들어지므로 대상은 학년과 반으로 적는다.
create table notice (
    id           uuid primary key default uuidv7(),
    school_id    uuid        not null default current_school_id(),
    term_id      uuid        not null,
    author_id    uuid        not null,
    title        text        not null check (title <> ''),
    body         text        not null check (body <> ''),
    whole_school boolean     not null,
    pinned       boolean     not null default false,
    created_at   timestamptz not null default now(),
    edited_at    timestamptz, -- 고친 적이 없으면 비어 있다.
    unique (school_id, id),
    foreign key (school_id, term_id) references term (school_id, id),
    foreign key (school_id, author_id) references account (school_id, id)
);
create index notice_term_idx on notice (term_id, created_at desc);

-- number가 비어 있으면 그 학년 전체이다.
create table notice_target (
    school_id uuid    not null default current_school_id(),
    notice_id uuid    not null,
    grade     integer not null check (grade between 1 and 6),
    number    integer check (number > 0),
    unique nulls not distinct (notice_id, grade, number),
    foreign key (school_id, notice_id) references notice (school_id, id) on delete cascade
);

do $$
declare
    name text;
begin
    foreach name in array array ['notice', 'notice_target']
    loop
        execute format('grant select, insert, update, delete on %I to uranus_app', name);
        execute format('alter table %I enable row level security', name);
        execute format('create policy school_scope on %I using (school_id = current_school_id())', name);
    end loop;
end
$$;
