package com.uranus.school.change;

/**
 * 날짜별 변경을 반영한 수업. 조회와 충돌 검사가 같은 기준을 쓰도록 여기에서만 정한다.
 */
public final class DailyLessons {

	/**
	 * :from부터 :to까지 날짜마다 실제로 하는 수업. "with daily as (" + SQL + ")"처럼 쓴다.
	 * 열은 date, period, length, block_id, lesson_id, term_id, original_date, moved이다.
	 * 교체로 옮긴 수업은 옮긴 날의 수업으로 나오고, 수업 하나는 block_id와 original_date로 구분한다.
	 */
	public static final String SQL = """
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

	/**
	 * 분반 하나를 그 날 실제로 가르치는 교사. 보강이 아니면 teacher_id와 original_id가 같다.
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

}
