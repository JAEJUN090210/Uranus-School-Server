package com.uranus.school.timetable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.uranus.school.masterdata.Slot;

/** 시간표와 그 안에 복사해 둔 수업. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class TimetableRepository {

	private static final String COLUMNS = "id, term_id, name, status, minutes, subject_spread, teacher_balance, "
			+ "period_variety, hard_penalty, soft_penalty, created_at, started_at, finished_at, effective_from";

	private final JdbcClient jdbc;

	TimetableRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<Timetable> list(UUID termId) {
		return jdbc.sql("select " + COLUMNS + " from timetable where term_id = :termId order by created_at desc")
			.param("termId", termId)
			.query(Timetable.class)
			.list();
	}

	Optional<Timetable> find(UUID id) {
		return jdbc.sql("select " + COLUMNS + " from timetable where id = :id")
			.param("id", id)
			.query(Timetable.class)
			.optional();
	}

	Optional<Timetable> findForUpdate(UUID id) {
		return jdbc.sql("select " + COLUMNS + " from timetable where id = :id for update")
			.param("id", id)
			.query(Timetable.class)
			.optional();
	}

	boolean isGenerating() {
		return jdbc.sql("select exists (select from timetable where status in ('QUEUED', 'RUNNING'))")
			.query(Boolean.class)
			.single();
	}

	UUID insert(UUID termId, String name, int minutes, Weights weights, Timetable.Status status) {
		return jdbc.sql("""
				insert into timetable (term_id, name, minutes, subject_spread, teacher_balance, period_variety, status)
				values (:termId, :name, :minutes, :spread, :balance, :variety, :status) returning id
				""")
			.param("termId", termId)
			.param("name", name)
			.param("minutes", minutes)
			.param("spread", weights.subjectSpread().name())
			.param("balance", weights.teacherBalance().name())
			.param("variety", weights.periodVariety().name())
			.param("status", status.name())
			.query(UUID.class)
			.single();
	}

	/** 학기의 현재 수업을 시간표에 복사한다. 시간을 고정한 수업은 그 자리에 놓는다. */
	void copyLessonsFromTerm(UUID id, UUID termId) {
		run("""
				insert into timetable_lesson (timetable_id, source_lesson_id, name)
				select :id, l.id, l.name from lesson l where l.term_id = :from
				""", id, termId);
		run("""
				insert into timetable_lesson_class (lesson_id, class_id)
				select tl.id, lc.class_id
				from timetable_lesson tl join lesson_class lc on lc.lesson_id = tl.source_lesson_id
				where tl.timetable_id = :id and lc.term_id = :from
				""", id, termId);
		// 학급 수업에 교실을 따로 정하지 않았으면 학급 교실을 쓴다.
		run("""
				insert into timetable_section (lesson_id, position, subject_id, room_id)
				select tl.id, s.position, s.subject_id, coalesce(s.room_id, (
				    select min(c.home_room_id::text)::uuid
				    from lesson_class lc join school_class c on c.id = lc.class_id
				    where lc.lesson_id = tl.source_lesson_id
				    having count(*) = 1
				       and (select count(*) from lesson_section o where o.lesson_id = tl.source_lesson_id) = 1))
				from timetable_lesson tl
				join lesson l on l.id = tl.source_lesson_id and l.term_id = :from
				join lesson_section s on s.lesson_id = l.id
				where tl.timetable_id = :id
				""", id, termId);
		run("""
				insert into timetable_section_teacher (section_id, teacher_id)
				select ts.id, st.teacher_id
				from timetable_lesson tl
				join lesson l on l.id = tl.source_lesson_id and l.term_id = :from
				join timetable_section ts on ts.lesson_id = tl.id
				join lesson_section s on s.lesson_id = l.id and s.position = ts.position
				join lesson_section_teacher st on st.section_id = s.id
				where tl.timetable_id = :id
				""", id, termId);
		run("""
				insert into timetable_block (lesson_id, block, length, day, period, pinned, fixed_day, fixed_period)
				select tl.id, b.position - 1, b.length, f.day, f.period, f.day is not null, f.day, f.period
				from timetable_lesson tl
				join lesson l on l.id = tl.source_lesson_id and l.term_id = :from
				cross join unnest(l.blocks) with ordinality as b (length, position)
				left join lesson_fixed_slot f on f.lesson_id = l.id and f.block = b.position - 1
				where tl.timetable_id = :id
				""", id, termId);
	}

	/** 다른 시간표에서 고정해 둔 수업의 위치를 가져온다. 그사이 없어지거나 나누는 방식이 바뀐 수업은 제외한다. */
	void copyPinnedBlocks(UUID id, UUID sourceId) {
		run("""
				update timetable_block b set day = o.day, period = o.period, pinned = true
				from timetable_lesson tl, timetable_lesson ol, timetable_block o
				where b.lesson_id = tl.id and tl.timetable_id = :id and b.fixed_day is null
				  and ol.timetable_id = :from and ol.source_lesson_id = tl.source_lesson_id
				  and o.lesson_id = ol.id and o.block = b.block and o.length = b.length and o.pinned
				""", id, sourceId);
	}

	/** 다른 시간표를 그대로 복사한다. */
	void copyLessonsFromTimetable(UUID id, UUID sourceId) {
		run("""
				insert into timetable_lesson (timetable_id, source_lesson_id, name)
				select :id, source_lesson_id, name from timetable_lesson where timetable_id = :from
				""", id, sourceId);
		String pair = " from timetable_lesson tl join timetable_lesson ol on ol.source_lesson_id = tl.source_lesson_id "
				+ "and ol.timetable_id = :from ";
		run("insert into timetable_lesson_class (lesson_id, class_id) select tl.id, c.class_id" + pair
				+ "join timetable_lesson_class c on c.lesson_id = ol.id where tl.timetable_id = :id", id, sourceId);
		run("insert into timetable_section (lesson_id, position, subject_id, room_id) "
				+ "select tl.id, s.position, s.subject_id, s.room_id" + pair
				+ "join timetable_section s on s.lesson_id = ol.id where tl.timetable_id = :id", id, sourceId);
		run("insert into timetable_section_teacher (section_id, teacher_id) select s.id, st.teacher_id" + pair
				+ "join timetable_section s on s.lesson_id = tl.id "
				+ "join timetable_section os on os.lesson_id = ol.id and os.position = s.position "
				+ "join timetable_section_teacher st on st.section_id = os.id where tl.timetable_id = :id", id,
				sourceId);
		run("insert into timetable_block (lesson_id, block, length, day, period, pinned, fixed_day, fixed_period) "
				+ "select tl.id, b.block, b.length, b.day, b.period, b.pinned, b.fixed_day, b.fixed_period" + pair
				+ "join timetable_block b on b.lesson_id = ol.id where tl.timetable_id = :id", id, sourceId);
	}

	private void run(String sql, UUID id, UUID from) {
		jdbc.sql(sql).param("id", id).param("from", from).update();
	}

	private record LessonRow(UUID id, UUID sourceLessonId, String name) {
	}

	private record BlockRow(UUID lessonId, UUID id, int length, Integer day, Integer period, boolean pinned,
			Integer fixedDay, Integer fixedPeriod) {

		Slot at() {
			return day == null ? null : new Slot(day, period);
		}

		Slot fixedAt() {
			return fixedDay == null ? null : new Slot(fixedDay, fixedPeriod);
		}

	}

	/** 시간표의 수업을 화면에 보여줄 형태와 검사할 형태로 함께 읽는다. */
	record Content(List<Timetable.Lesson> lessons, List<Unit> units) {
	}

	Content content(UUID id) {
		Map<UUID, List<UUID>> classes = new HashMap<>();
		jdbc.sql("""
				select lc.lesson_id, lc.class_id
				from timetable_lesson_class lc
				join timetable_lesson l on l.id = lc.lesson_id
				join school_class c on c.id = lc.class_id
				where l.timetable_id = :id order by c.grade, c.number
				""").param("id", id).query(rs -> {
			add(classes, rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
		});
		Map<UUID, List<UUID>> teachers = new HashMap<>();
		jdbc.sql("""
				select st.section_id, st.teacher_id
				from timetable_section_teacher st
				join timetable_section s on s.id = st.section_id
				join timetable_lesson l on l.id = s.lesson_id
				where l.timetable_id = :id order by st.teacher_id
				""").param("id", id).query(rs -> {
			add(teachers, rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
		});
		Map<UUID, List<Timetable.Section>> sections = new HashMap<>();
		jdbc.sql("""
				select s.lesson_id, s.id, s.subject_id, s.room_id
				from timetable_section s join timetable_lesson l on l.id = s.lesson_id
				where l.timetable_id = :id order by s.position
				""").param("id", id).query(rs -> {
			add(sections, rs.getObject(1, UUID.class), new Timetable.Section(rs.getObject(3, UUID.class),
					rs.getObject(4, UUID.class), teachers.getOrDefault(rs.getObject(2, UUID.class), List.of())));
		});
		Map<UUID, List<BlockRow>> blocks = new HashMap<>();
		jdbc.sql("""
				select b.lesson_id, b.id, b.length, b.day, b.period, b.pinned, b.fixed_day, b.fixed_period
				from timetable_block b join timetable_lesson l on l.id = b.lesson_id
				where l.timetable_id = :id order by b.block
				""")
			.param("id", id)
			.query(BlockRow.class)
			.list()
			.forEach(block -> add(blocks, block.lessonId(), block));

		List<Timetable.Lesson> lessons = new ArrayList<>();
		List<Unit> units = new ArrayList<>();
		jdbc.sql("select id, source_lesson_id, name from timetable_lesson where timetable_id = :id order by id")
			.param("id", id)
			.query(LessonRow.class)
			.list()
			.forEach(row -> {
				List<UUID> classIds = classes.getOrDefault(row.id(), List.of());
				List<Timetable.Section> lessonSections = sections.getOrDefault(row.id(), List.of());
				List<BlockRow> lessonBlocks = blocks.getOrDefault(row.id(), List.of());
				lessons.add(new Timetable.Lesson(row.sourceLessonId(), row.name(), classIds, lessonSections,
						lessonBlocks.stream()
							.map(block -> new Timetable.Block(block.id(), block.length(), block.day(), block.period(),
									block.pinned(), block.fixedDay() != null))
							.toList()));
				Set<UUID> teacherIds = new HashSet<>();
				lessonSections.forEach(section -> teacherIds.addAll(section.teacherIds()));
				Set<UUID> roomIds = lessonSections.stream()
					.map(Timetable.Section::roomId)
					.filter(room -> room != null)
					.collect(Collectors.toSet());
				Set<String> subjectKeys = subjectKeys(row.sourceLessonId(), classIds,
						lessonSections.stream().map(Timetable.Section::subjectId).toList());
				lessonBlocks.forEach(block -> units
					.add(new Unit(block.id(), row.sourceLessonId(), block.length(), Set.copyOf(classIds), teacherIds,
							roomIds, subjectKeys, block.at(), block.fixedAt(), block.pinned())));
			});
		return new Content(lessons, units);
	}

	/** 분반이 여러 개인 이동수업은 묶음 전체를 한 과목으로 본다. */
	static Set<String> subjectKeys(UUID lessonId, List<UUID> classIds, List<UUID> subjectIds) {
		return subjectIds.size() > 1 ? Set.of(lessonId.toString())
				: classIds.stream().map(classId -> classId + ":" + subjectIds.getFirst()).collect(Collectors.toSet());
	}

	private static <T> void add(Map<UUID, List<T>> map, UUID key, T value) {
		map.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
	}

	boolean moveBlock(UUID id, UUID blockId, Slot slot, boolean pinned) {
		return jdbc.sql("""
				update timetable_block b
				set day = cast(:day as integer), period = cast(:period as integer), pinned = :pinned
				from timetable_lesson l
				where b.id = :blockId and l.id = b.lesson_id and l.timetable_id = :id
				""")
			.param("id", id)
			.param("blockId", blockId)
			.param("day", slot == null ? null : slot.day())
			.param("period", slot == null ? null : slot.period())
			.param("pinned", pinned)
			.update() == 1;
	}

	void placeBlocks(Map<UUID, Slot> starts) {
		List<Map.Entry<UUID, Slot>> placed = starts.entrySet().stream().filter(entry -> entry.getValue() != null).toList();
		jdbc.sql("""
				update timetable_block b set day = p.day, period = p.period
				from unnest(string_to_array(:ids, ',')::uuid[], string_to_array(:days, ',')::integer[],
				            string_to_array(:periods, ',')::integer[]) as p (id, day, period)
				where b.id = p.id
				""")
			.param("ids", placed.stream().map(entry -> entry.getKey().toString()).collect(Collectors.joining(",")))
			.param("days", placed.stream().map(entry -> entry.getValue().day().toString()).collect(Collectors.joining(",")))
			.param("periods",
					placed.stream().map(entry -> entry.getValue().period().toString()).collect(Collectors.joining(",")))
			.update();
	}

	void rename(UUID id, String name) {
		jdbc.sql("update timetable set name = :name where id = :id").param("id", id).param("name", name).update();
	}

	void delete(UUID id) {
		jdbc.sql("delete from timetable where id = :id").param("id", id).update();
	}

	boolean hasPublished(UUID termId) {
		return jdbc.sql("select exists (select from timetable where term_id = :termId and effective_from is not null)")
			.param("termId", termId)
			.query(Boolean.class)
			.single();
	}

	/** 같은 날 시작하는 시간표가 이미 있으면 초안으로 되돌리고 바꾼다. */
	void publish(UUID id, UUID termId, LocalDate effectiveFrom) {
		jdbc.sql("""
				update timetable set effective_from = null, published_at = null
				where term_id = :termId and effective_from = :date
				""")
			.param("termId", termId)
			.param("date", effectiveFrom)
			.update();
		jdbc.sql("update timetable set effective_from = :date, published_at = now() where id = :id")
			.param("id", id)
			.param("date", effectiveFrom)
			.update();
	}

	void unpublish(UUID id) {
		jdbc.sql("update timetable set effective_from = null, published_at = null where id = :id").param("id", id).update();
	}

}
