package com.uranus.school.change;

import java.sql.Array;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.change.DayPlan.Unavailable;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 날짜별 변경을 반영한 수업을 읽는다. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class DayPlanRepository {

	private final JdbcClient jdbc;

	DayPlanRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 같은 학기의 변경과 시간표 공개가 동시에 일어나지 않게 한다. */
	void lockTerm(LocalDate date) {
		jdbc.sql("select id from term where :date between starts_on and ends_on for update")
			.param("date", date)
			.query(UUID.class)
			.optional();
	}

	/** 수업을 실제로 하는 날의 모든 수업. 교체로 옮긴 수업이면 옮긴 날을 읽는다. */
	DayPlan dayOf(UUID blockId, LocalDate originalDate) {
		LocalDate date = jdbc.sql("select date from applied_move where block_id = :blockId and original_date = :date")
			.param("blockId", blockId)
			.param("date", originalDate)
			.query(LocalDate.class)
			.optional()
			.orElse(originalDate);
		return plan(date, date);
	}

	DayPlan plan(LocalDate from, LocalDate to) {
		List<Placed> lessons = jdbc.sql("with daily as (" + DailyLessons.SQL + ")" + """
				select daily.*, false as makeup, p.starts_at,
				       daily.length < (select b.length from timetable_block b where b.id = daily.block_id) as cut,
				       array(select c.grade || '-' || c.number
				             from timetable_lesson_class lc join school_class c on c.id = lc.class_id
				             where lc.lesson_id = daily.lesson_id and exists (
				                 select from generate_series(daily.period, daily.period + daily.length - 1) n
				                 where not exists (
				                     select from closed_time t
				                     where t.date = daily.date and n between t.first_period and t.last_period
				                       and (t.grade is null or t.grade = c.grade) and (t.number is null or t.number = c.number)))
				             order by c.grade, c.number) as classes,
				       (select count(*) from timetable_section s where s.lesson_id = daily.lesson_id) as sections,
				       array(select s.room_id from timetable_section s
				             where s.lesson_id = daily.lesson_id and s.room_id is not null) as rooms,
				       array(select x.teacher_id from timetable_section s, lateral %1$s x
				             where s.lesson_id = daily.lesson_id) as teachers,
				       array(select x.original_id from timetable_section s, lateral %1$s x
				             where s.lesson_id = daily.lesson_id) as original_teachers
				from daily join term_period p on p.term_id = daily.term_id and p.period = daily.period
				union all
				select m.date, m.period, m.length, m.id, null, c.term_id, m.date, false, false, null, true, p.starts_at, false,
				       array[c.grade || '-' || c.number], 1, array_remove(array[m.room_id], null), array[m.teacher_id],
				       array[m.teacher_id]
				from makeup m
				join school_class c on c.id = m.class_id
				join term_period p on p.term_id = c.term_id and p.period = m.period
				where m.date between :from and :to
				order by date, period, block_id
				""".formatted(DailyLessons.TEACHERS))
			.param("from", from)
			.param("to", to)
			.query((rs, _) -> new Placed(rs.getObject("block_id", UUID.class),
					rs.getObject("original_date", LocalDate.class), rs.getBoolean("moved"), rs.getBoolean("makeup"),
					rs.getBoolean("cut"),
					rs.getObject("date", LocalDate.class).atTime(rs.getObject("starts_at", LocalTime.class)),
					rs.getInt("period"), rs.getInt("length"), rs.getObject("term_id", UUID.class),
					List.of((String[]) rs.getArray("classes").getArray()), rs.getInt("sections"), ids(rs.getArray("rooms")),
					ids(rs.getArray("teachers")), ids(rs.getArray("original_teachers"))))
			.list();
		return new DayPlan(lessons, Set.copyOf(jdbc.sql("""
				select u.term_id, u.teacher_id, u.day, u.period
				from teacher_unavailable u join term on term.id = u.term_id
				where term.starts_on <= :to and term.ends_on >= :from
				""").param("from", from).param("to", to).query(Unavailable.class).list()));
	}

	private static Set<UUID> ids(Array array) throws SQLException {
		return Set.copyOf(List.of((UUID[]) array.getArray()));
	}

}
