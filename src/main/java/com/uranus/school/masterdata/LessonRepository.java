package com.uranus.school.masterdata;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.uranus.school.masterdata.Lesson.FixedSlot;
import com.uranus.school.masterdata.Lesson.Section;
import com.uranus.school.masterdata.Lesson.SectionInput;

@Repository
public class LessonRepository {

	private final JdbcClient jdbc;

	LessonRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private record Row(UUID id, String name, String blocks) {
	}

	public List<Lesson> list(UUID termId) {
		return find(termId, null);
	}

	Optional<Lesson> find(UUID id) {
		return find(null, id).stream().findFirst();
	}

	/** 수업이 많아도 쿼리 수가 늘지 않도록 하위 자료를 한 번에 읽는다. */
	private List<Lesson> find(UUID termId, UUID lessonId) {
		String filter = lessonId != null ? "l.id = :id" : "l.term_id = :id";
		UUID id = lessonId != null ? lessonId : termId;

		Map<UUID, List<UUID>> classes = new HashMap<>();
		jdbc.sql("select lc.lesson_id, lc.class_id from lesson_class lc join lesson l on l.id = lc.lesson_id "
				+ "join school_class c on c.id = lc.class_id where " + filter + " order by c.grade, c.number")
			.param("id", id)
			.query(rs -> {
				add(classes, rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
			});
		Map<UUID, List<UUID>> teachers = new HashMap<>();
		jdbc.sql("select st.section_id, st.teacher_id from lesson_section_teacher st "
				+ "join lesson_section s on s.id = st.section_id join lesson l on l.id = s.lesson_id "
				+ "join teacher t on t.id = st.teacher_id where " + filter + " order by t.name, t.id")
			.param("id", id)
			.query(rs -> {
				add(teachers, rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
			});
		Map<UUID, List<Section>> sections = new HashMap<>();
		jdbc.sql("select s.lesson_id, s.id, s.subject_id, s.room_id from lesson_section s "
				+ "join lesson l on l.id = s.lesson_id where " + filter + " order by s.position")
			.param("id", id)
			.query(rs -> {
				UUID sectionId = rs.getObject(2, UUID.class);
				add(sections, rs.getObject(1, UUID.class), new Section(sectionId, rs.getObject(3, UUID.class),
						rs.getObject(4, UUID.class), teachers.getOrDefault(sectionId, List.of())));
			});
		Map<UUID, List<FixedSlot>> fixedSlots = new HashMap<>();
		jdbc.sql("select f.lesson_id, f.block, f.day, f.period from lesson_fixed_slot f "
				+ "join lesson l on l.id = f.lesson_id where " + filter + " order by f.block")
			.param("id", id)
			.query(rs -> {
				add(fixedSlots, rs.getObject(1, UUID.class), new FixedSlot(rs.getInt(2), rs.getInt(3), rs.getInt(4)));
			});
		return jdbc.sql("select l.id, l.name, array_to_string(l.blocks, ',') as blocks from lesson l where " + filter
				+ " order by l.id")
			.param("id", id)
			.query(Row.class)
			.stream()
			.map(row -> new Lesson(row.id(), row.name(), classes.getOrDefault(row.id(), List.of()),
					Arrays.stream(row.blocks().split(",")).map(Integer::valueOf).toList(),
					sections.getOrDefault(row.id(), List.of()), fixedSlots.getOrDefault(row.id(), List.of())))
			.toList();
	}

	private static <T> void add(Map<UUID, List<T>> map, UUID key, T value) {
		map.computeIfAbsent(key, id -> new ArrayList<>()).add(value);
	}

	UUID insert(UUID termId, Lesson.Input input) {
		UUID id = jdbc.sql("""
				insert into lesson (term_id, name, blocks)
				values (:termId, cast(:name as text), string_to_array(:blocks, ',')::integer[]) returning id
				""")
			.param("termId", termId)
			.param("name", name(input))
			.param("blocks", blocks(input))
			.query(UUID.class)
			.single();
		insertChildren(termId, id, input);
		return id;
	}

	boolean update(UUID termId, UUID id, Lesson.Input input) {
		int updated = jdbc.sql("""
				update lesson set name = cast(:name as text), blocks = string_to_array(:blocks, ',')::integer[]
				where id = :id and term_id = :termId
				""")
			.param("id", id)
			.param("termId", termId)
			.param("name", name(input))
			.param("blocks", blocks(input))
			.update();
		if (updated == 0) {
			return false;
		}
		for (String table : List.of("lesson_class", "lesson_section", "lesson_fixed_slot")) {
			jdbc.sql("delete from " + table + " where lesson_id = :id").param("id", id).update();
		}
		insertChildren(termId, id, input);
		return true;
	}

	boolean delete(UUID termId, UUID id) {
		return jdbc.sql("delete from lesson where id = :id and term_id = :termId")
			.param("id", id)
			.param("termId", termId)
			.update() == 1;
	}

	private void insertChildren(UUID termId, UUID id, Lesson.Input input) {
		for (UUID classId : input.classIds()) {
			jdbc.sql("insert into lesson_class (term_id, lesson_id, class_id) values (:termId, :id, :classId)")
				.param("termId", termId)
				.param("id", id)
				.param("classId", classId)
				.update();
		}
		for (int i = 0; i < input.sections().size(); i++) {
			SectionInput section = input.sections().get(i);
			UUID sectionId = jdbc.sql("""
					insert into lesson_section (lesson_id, position, subject_id, room_id)
					values (:id, :position, :subjectId, cast(:roomId as uuid)) returning id
					""")
				.param("id", id)
				.param("position", i)
				.param("subjectId", section.subjectId())
				.param("roomId", section.roomId())
				.query(UUID.class)
				.single();
			for (UUID teacherId : section.teacherIds()) {
				jdbc.sql("insert into lesson_section_teacher (section_id, teacher_id) values (:sectionId, :teacherId)")
					.param("sectionId", sectionId)
					.param("teacherId", teacherId)
					.update();
			}
		}
		for (FixedSlot slot : input.fixedSlots()) {
			jdbc.sql("""
					insert into lesson_fixed_slot (lesson_id, block, day, period) values (:id, :block, :day, :period)
					""")
				.param("id", id)
				.param("block", slot.block())
				.param("day", slot.day())
				.param("period", slot.period())
				.update();
		}
	}

	private static String name(Lesson.Input input) {
		return input.name() == null || input.name().isBlank() ? null : input.name().strip();
	}

	private static String blocks(Lesson.Input input) {
		return input.blocks().stream().map(String::valueOf).collect(Collectors.joining(","));
	}

}
