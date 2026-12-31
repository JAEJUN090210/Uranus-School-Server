package com.uranus.school.viewing;

import java.sql.Array;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.change.DailyLessons;
import com.uranus.school.viewing.WeekTimetable.Closure;
import com.uranus.school.viewing.WeekTimetable.Lesson;
import com.uranus.school.viewing.WeekTimetable.Section;
import com.uranus.school.viewing.WeekTimetable.Time;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 공개된 시간표만 읽는다. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class ViewingRepository {

	private final JdbcClient jdbc;

	ViewingRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** timetableId가 null이면 학기 중이지만 그 날 적용되는 시간표가 없다. */
	record Applied(LocalDate date, UUID termId, UUID timetableId, OffsetDateTime publishedAt) {
	}

	/** 날짜마다 적용되는 시간표. 주 중간에 새 시간표가 시작되면 날짜에 따라 다르다. 학기가 아닌 날은 빠진다. */
	List<Applied> applied(LocalDate from, LocalDate to) {
		return jdbc.sql("""
				select d.date, term.id as term_id, t.id as timetable_id, t.published_at
				from (select cast(g as date) as date
				      from generate_series(cast(:from as timestamp), cast(:to as timestamp), interval '1 day') g) d
				join term on d.date between term.starts_on and term.ends_on
				left join lateral (
				    select id, published_at from timetable
				    where term_id = term.id and effective_from <= d.date
				    order by effective_from desc limit 1) t on true
				order by d.date
				""").param("from", from).param("to", to).query(Applied.class).list();
	}

	record Teacher(UUID id, String name) {
	}

	record Room(UUID id, String name) {
	}

	record Subject(UUID id, String name) {
	}

	List<Subject> subjects() {
		return jdbc.sql("select id, name from subject order by name").query(Subject.class).list();
	}

	List<Teacher> teachers() {
		return jdbc.sql("select id, " + DISPLAY_NAME + " as name from teacher t where active order by name, id")
			.query(Teacher.class)
			.list();
	}

	List<Room> rooms() {
		return jdbc.sql("select id, name from room order by name").query(Room.class).list();
	}

	Optional<UUID> teacherOf(UUID accountId) {
		return jdbc.sql("select id from teacher where account_id = :accountId")
			.param("accountId", accountId)
			.query(UUID.class)
			.optional();
	}

	boolean exists(Target target, List<UUID> termIds) {
		return switch (target) {
			case Target.OfClass(int grade, int number) -> jdbc.sql("""
					select exists (select from school_class
					               where term_id in (:terms) and grade = :grade and number = :number)
					""")
				.param("terms", termIds)
				.param("grade", grade)
				.param("number", number)
				.query(Boolean.class)
				.single();
			case Target.OfTeacher(UUID id) -> exists("teacher", id);
			case Target.OfRoom(UUID id) -> exists("room", id);
		};
	}

	private boolean exists(String table, UUID id) {
		return jdbc.sql("select exists (select from " + table + " where id = :id)")
			.param("id", id)
			.query(Boolean.class)
			.single();
	}

	private static final String DISPLAY_NAME = "t.name || coalesce('(' || t.label || ')', '')";

	/** removed는 원래 이 시간표에 있었지만 그 날 하지 않는 수업이다. */
	record DayLessons(List<Lesson> lessons, List<Lesson> removed) {

		static final DayLessons NONE = new DayLessons(List.of(), List.of());

	}

	/**
	 * 날짜별 수업. 교사나 교실의 시간표에는 그 교사나 교실의 분반만 담는다.
	 *
	 * @param withLabel 동명이인을 구분하는 말을 교사 이름에 붙인다.
	 */
	Map<LocalDate, DayLessons> lessons(LocalDate from, LocalDate to, Target target, boolean withLabel) {
		String filter = switch (target) {
			case Target.OfClass _ -> """
					exists (select from timetable_lesson_class lc join school_class c on c.id = lc.class_id
					        where lc.lesson_id = l.id and c.grade = :grade and c.number = :number)
					""";
			case Target.OfTeacher _ -> "exists (select from " + DailyLessons.TEACHERS + " x where :id in (x.teacher_id, x.original_id))";
			case Target.OfRoom _ -> "s.room_id = :id";
		};
		// 한 학급의 시간표에서는 다른 반이 하더라도 그 학급이 하지 않으면 삭제한 수업이다.
		String attending = target instanceof Target.OfClass ? "c.grade = :grade and c.number = :number" : "true";
		// 교체로 옮겨 갔거나, 삭제했거나, 대강으로 빠진 교사의 시간표에서는 하지 않는 수업이다.
		String removed = target instanceof Target.OfTeacher
				? "not exists (select from " + DailyLessons.TEACHERS + " x where x.teacher_id = :id)" : "false";
		String gone = """
				select m.original_date as date, b.period, b.length, b.id as block_id, l.id as lesson_id, m.original_date,
				       m.date as moved_to_date, m.period as moved_to_period
				from applied_move m
				join timetable_block b on b.id = m.block_id
				join timetable_lesson l on l.id = b.lesson_id
				where m.original_date between :from and :to and l.timetable_id = applied_timetable(m.original_date)
				""";
		Map<String, Object> params = new HashMap<>(Map.of("from", from, "to", to));
		switch (target) {
			case Target.OfClass(int grade, int number) -> params.putAll(Map.of("grade", grade, "number", number));
			case Target.OfTeacher(UUID id) -> params.put("id", id);
			case Target.OfRoom(UUID id) -> params.put("id", id);
		}
		String name = withLabel ? DISPLAY_NAME : "t.name";
		record Key(LocalDate date, UUID blockId, LocalDate originalDate, int period, boolean removed) {
		}
		Map<Key, Lesson> lessons = new LinkedHashMap<>();
		jdbc.sql("with daily as (" + DailyLessons.withClosed(attending) + "), gone as (" + gone + "), shown as (" + """
				    select date, period, length, block_id, lesson_id, original_date, moved, closed, reason,
				           cast(null as date) as moved_to_date, cast(null as integer) as moved_to_period
				    from daily
				    union all
				    select date, period, length, block_id, lesson_id, original_date, false, false, null, moved_to_date, moved_to_period
				    from gone
				)
				select daily.date, daily.block_id, daily.original_date, daily.moved_to_date, daily.moved_to_period,
				       daily.moved, daily.closed, daily.reason, (select period from timetable_block where id = daily.block_id) as original_period,
				       l.source_lesson_id, daily.period, daily.length, l.name,
				       array(select c.grade || '-' || c.number
				             from timetable_lesson_class lc join school_class c on c.id = lc.class_id
				             where lc.lesson_id = l.id order by c.grade, c.number) as classes,
				       s.subject_id, su.name as subject, su.short_name, r.name as room,
				       %s as teachers, %s as original_teachers, %s as changed,
				       daily.moved_to_date is not null or daily.closed or %s as removed
				from shown daily
				join timetable_lesson l on l.id = daily.lesson_id
				join timetable_section s on s.lesson_id = l.id
				join subject su on su.id = s.subject_id
				left join room r on r.id = s.room_id
				where %s
				order by daily.date, daily.period, daily.block_id, s.position
				""".formatted(names(name, "teacher_id"), names(name, "original_id"),
				"exists (select from " + DailyLessons.TEACHERS + " x where x.teacher_id <> x.original_id)", removed, filter))
			.params(params)
			.query(rs -> {
				Key key = new Key(rs.getObject("date", LocalDate.class), rs.getObject("block_id", UUID.class),
						rs.getObject("original_date", LocalDate.class), rs.getInt("period"), rs.getBoolean("removed"));
				Lesson lesson = lessons.get(key);
				if (lesson == null) {
					lesson = new Lesson(key.blockId(), rs.getObject("source_lesson_id", UUID.class),
							key.period(), rs.getInt("length"), rs.getString("name"),
							strings(rs.getArray("classes")),
							rs.getBoolean("moved") ? new Time(key.originalDate(), rs.getInt("original_period")) : null,
							rs.getObject("moved_to_date") == null ? null
									: new Time(rs.getObject("moved_to_date", LocalDate.class), rs.getInt("moved_to_period")),
							false,
							rs.getBoolean("closed") ? new Closure(rs.getString("reason")) : null, new ArrayList<>());
					lessons.put(key, lesson);
				}
				lesson.sections()
					.add(new Section(rs.getObject("subject_id", UUID.class), rs.getString("subject"),
							rs.getString("short_name"), rs.getString("room"), strings(rs.getArray("teachers")),
							rs.getBoolean("changed") ? strings(rs.getArray("original_teachers")) : null));
			});
		Map<LocalDate, DayLessons> days = new HashMap<>();
		lessons.forEach((key, lesson) -> {
			DayLessons day = days.computeIfAbsent(key.date(), date -> new DayLessons(new ArrayList<>(), new ArrayList<>()));
			(key.removed() ? day.removed() : day.lessons()).add(lesson);
		});
		addMakeups(days, params, target, name);
		return days;
	}

	private void addMakeups(Map<LocalDate, DayLessons> days, Map<String, Object> params, Target target, String name) {
		String filter = switch (target) {
			case Target.OfClass _ -> "c.grade = :grade and c.number = :number";
			case Target.OfTeacher _ -> "m.teacher_id = :id";
			case Target.OfRoom _ -> "m.room_id = :id";
		};
		jdbc.sql("""
				select m.id, m.date, m.period, m.length, c.grade || '-' || c.number as school_class, m.subject_id,
				       su.name as subject, su.short_name, r.name as room, %s as teacher
				from makeup m
				join school_class c on c.id = m.class_id
				join subject su on su.id = m.subject_id
				join teacher t on t.id = m.teacher_id
				left join room r on r.id = m.room_id
				where m.date between :from and :to and %s
				""".formatted(name, filter)).params(params).query(rs -> {
			UUID id = rs.getObject("id", UUID.class);
			Section section = new Section(rs.getObject("subject_id", UUID.class), rs.getString("subject"),
					rs.getString("short_name"), rs.getString("room"), List.of(rs.getString("teacher")), null);
			List<Lesson> lessons = days
				.computeIfAbsent(rs.getObject("date", LocalDate.class),
						_ -> new DayLessons(new ArrayList<>(), new ArrayList<>()))
				.lessons();
			lessons.add(new Lesson(id, id, rs.getInt("period"), rs.getInt("length"), null,
					List.of(rs.getString("school_class")), null, null, true, null, List.of(section)));
			lessons.sort(Comparator.comparingInt(Lesson::period));
		});
	}

	private static String names(String name, String column) {
		return "array(select " + name + " from " + DailyLessons.TEACHERS + " x join teacher t on t.id = x." + column
				+ " order by t.name, t.id)";
	}

	private static List<String> strings(Array array) throws SQLException {
		return List.of((String[]) array.getArray());
	}

}
