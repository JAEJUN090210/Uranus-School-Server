package com.uranus.school.viewing;

import java.sql.Array;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.viewing.WeekTimetable.Lesson;
import com.uranus.school.viewing.WeekTimetable.Section;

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

	/** 그 날이 속한 학기, 없으면 다가올 학기, 그것도 없으면 가장 최근 학기. */
	Optional<UUID> nearestTerm(LocalDate date) {
		return jdbc.sql("""
				select id from term
				order by case when :date between starts_on and ends_on then 0 when starts_on > :date then 1 else 2 end,
				         abs(starts_on - :date)
				limit 1
				""").param("date", date).query(UUID.class).optional();
	}

	record Teacher(UUID id, String name) {
	}

	record Room(UUID id, String name) {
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

	/**
	 * 요일(1~5)별 수업. 교사나 교실의 시간표에는 그 교사나 교실의 분반만 담는다.
	 *
	 * @param withLabel 동명이인을 구분하는 말을 교사 이름에 붙인다.
	 */
	Map<Integer, List<Lesson>> lessons(UUID timetableId, Target target, boolean withLabel) {
		String filter = switch (target) {
			case Target.OfClass _ -> """
					exists (select from timetable_lesson_class lc join school_class c on c.id = lc.class_id
					        where lc.lesson_id = l.id and c.grade = :grade and c.number = :number)
					""";
			case Target.OfTeacher _ ->
				"exists (select from timetable_section_teacher st where st.section_id = s.id and st.teacher_id = :id)";
			case Target.OfRoom _ -> "s.room_id = :id";
		};
		Map<String, Object> params = new HashMap<>(Map.of("timetableId", timetableId));
		switch (target) {
			case Target.OfClass(int grade, int number) -> params.putAll(Map.of("grade", grade, "number", number));
			case Target.OfTeacher(UUID id) -> params.put("id", id);
			case Target.OfRoom(UUID id) -> params.put("id", id);
		}
		record Key(int day, UUID blockId) {
		}
		Map<Key, Lesson> lessons = new LinkedHashMap<>();
		jdbc.sql("""
				select b.day, b.id, l.source_lesson_id, b.period, b.length, l.name,
				       array(select c.grade || '-' || c.number
				             from timetable_lesson_class lc join school_class c on c.id = lc.class_id
				             where lc.lesson_id = l.id order by c.grade, c.number) as classes,
				       s.subject_id, su.name as subject, su.short_name, r.name as room,
				       array(select %s from timetable_section_teacher st join teacher t on t.id = st.teacher_id
				             where st.section_id = s.id order by t.name, t.id) as teachers
				from timetable_lesson l
				join timetable_block b on b.lesson_id = l.id and b.day is not null
				join timetable_section s on s.lesson_id = l.id
				join subject su on su.id = s.subject_id
				left join room r on r.id = s.room_id
				where l.timetable_id = :timetableId and %s
				order by b.day, b.period, b.id, s.position
				""".formatted(withLabel ? DISPLAY_NAME : "t.name", filter)).params(params).query(rs -> {
			Key key = new Key(rs.getInt("day"), rs.getObject("id", UUID.class));
			Lesson lesson = lessons.get(key);
			if (lesson == null) {
				lesson = new Lesson(key.blockId(), rs.getObject("source_lesson_id", UUID.class), rs.getInt("period"),
						rs.getInt("length"), rs.getString("name"), strings(rs.getArray("classes")), new ArrayList<>());
				lessons.put(key, lesson);
			}
			lesson.sections()
				.add(new Section(rs.getObject("subject_id", UUID.class), rs.getString("subject"),
						rs.getString("short_name"), rs.getString("room"), strings(rs.getArray("teachers"))));
		});
		Map<Integer, List<Lesson>> days = new HashMap<>();
		lessons.forEach((key, lesson) -> days.computeIfAbsent(key.day(), day -> new ArrayList<>()).add(lesson));
		return days;
	}

	private static List<String> strings(Array array) throws SQLException {
		return List.of((String[]) array.getArray());
	}

}
