package com.uranus.school.change;

/**
 * 날짜별 변경을 반영한 수업. 조회와 충돌 검사가 같은 기준을 쓰도록 여기에서만 정한다.
 */
public final class DailyLessons {

	/** 교체를 반영해 수업을 하기로 한 날과 교시. */
	private static final String PLACED = """
			select d.date, b.period, b.length, b.id as block_id, l.id as lesson_id, term.id as term_id,
			       d.date as original_date, false as moved
			from (select cast(g as date) as date
			      from generate_series(cast(:from as timestamp), cast(:to as timestamp), interval '1 day') g) d
			join term on d.date between term.starts_on and term.ends_on
			join lateral (
			    select id from timetable
			    where term_id = term.id and effective_from <= d.date
			    order by effective_from desc limit 1) applied on true
			join timetable_lesson l on l.timetable_id = applied.id
			join timetable_block b on b.lesson_id = l.id and b.day = extract(isodow from d.date)
			where not exists (select from applied_move m where m.block_id = b.id and m.original_date = d.date)
			union all
			select m.date, m.period, b.length, b.id, l.id, t.term_id, m.original_date, true
			from applied_move m
			join timetable_block b on b.id = m.block_id
			join timetable_lesson l on l.id = b.lesson_id
			join timetable t on t.id = l.timetable_id
			where m.date between :from and :to and t.id = applied_timetable(m.date)
			""";

	/** 듣는 반이 하나라도 있으면 하는 수업. 열은 withClosed와 같다. */
	public static final String SQL = "select * from (" + withClosed("true") + ") lessons where not closed";

	/**
	 * 분반 하나를 그 날 실제로 가르치는 교사. 대강이 아니면 teacher_id와 original_id가 같다.
	 * daily와 timetable_section s가 있는 자리에서 "from " + TEACHERS + " x"처럼 쓴다.
	 */
	public static final String TEACHERS = """
			(select coalesce(sub.substitute_id, st.teacher_id) as teacher_id, st.teacher_id as original_id
			 from timetable_section_teacher st
			 left join substitution sub on sub.block_id = daily.block_id and sub.date = daily.original_date
			     and sub.teacher_id = st.teacher_id
			 where st.section_id = s.id)
			""";

	private DailyLessons() {
	}

	/**
	 * :from부터 :to까지 날짜마다의 수업. "with daily as (" + SQL + ")"처럼 쓴다.
	 * 열은 date, period, length, block_id, lesson_id, term_id, original_date, moved, closed, reason이다.
	 * 교체로 옮긴 수업은 옮긴 날의 수업으로 나오고, 수업 하나는 block_id와 original_date로 구분한다.
	 * 이어서 하는 수업의 일부 교시만 삭제했으면 하는 교시와 하지 않는 교시로 나뉘어 나온다.
	 *
	 * @param attending 이 조건에 맞는 학급(c)이 모두 하지 않으면 삭제한 수업으로 본다. 한 학급의 시간표에서는 그 학급만 본다.
	 */
	public static String withClosed(String attending) {
		return """
				with placed as ({placed})
				select p.*, false as closed, cast(null as text) as reason
				from placed p
				where not exists (select from closed_time t
				                  where t.date = p.date and t.first_period < p.period + p.length and t.last_period >= p.period)
				union all
				select p.date, part.period, part.length, p.block_id, p.lesson_id, p.term_id, p.original_date, p.moved,
				       part.closed, part.reason
				from placed p
				cross join lateral (
				    select cast(min(n) as integer) as period, cast(count(*) as integer) as length, closed, reason
				    from (select n, closed, reason, n - row_number() over (partition by closed, reason order by n) as island
				          from (select n, closed, case when closed then (
				                           select string_agg(distinct t.reason, ', ')
				                           from closed_time t
				                           join timetable_lesson_class lc on lc.lesson_id = p.lesson_id
				                           join school_class c on c.id = lc.class_id
				                           where t.date = p.date and n between t.first_period and t.last_period
				                             and (t.grade is null or t.grade = c.grade)
				                             and (t.number is null or t.number = c.number) and {attending}) end as reason
				                from generate_series(p.period, p.period + p.length - 1) n
				                cross join lateral (
				                    select not exists (
				                        select from timetable_lesson_class lc join school_class c on c.id = lc.class_id
				                        where lc.lesson_id = p.lesson_id and {attending}
				                          and not exists (
				                              select from closed_time t
				                              where t.date = p.date and n between t.first_period and t.last_period
				                                and (t.grade is null or t.grade = c.grade)
				                                and (t.number is null or t.number = c.number))) as closed) state) periods) islands
				    group by closed, reason, island) part
				where exists (select from closed_time t
				              where t.date = p.date and t.first_period < p.period + p.length and t.last_period >= p.period)
				""".replace("{placed}", PLACED).replace("{attending}", "(" + attending + ")");
	}

}
