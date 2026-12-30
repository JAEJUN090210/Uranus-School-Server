package com.uranus.school.masterdata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Validator;

import org.springframework.stereotype.Component;

import com.uranus.school.common.ApiException;
import com.uranus.school.excel.ExcelErrors;
import com.uranus.school.excel.ExcelReader;
import com.uranus.school.excel.ExcelRow;
import com.uranus.school.masterdata.Lesson.FixedSlot;
import com.uranus.school.masterdata.Lesson.SectionInput;

/**
 * 기초 자료 엑셀을 저장한다. 학교 범위에서 호출해야 하며, 오류가 있으면 예외를 던져 트랜잭션 전체를 되돌린다.
 */
@Component
class MasterDataImport {

	private static final int MAX_HOURS = 20;

	private static final String DEFAULT_ROOM_TYPE = "일반 교실";

	private final SubjectRepository subjects;

	private final RoomRepository rooms;

	private final TeacherRepository teachers;

	private final TermRepository terms;

	private final LessonRepository lessons;

	private final TermService termService;

	private final Validator validator;

	MasterDataImport(SubjectRepository subjects, RoomRepository rooms, TeacherRepository teachers,
			TermRepository terms, LessonRepository lessons, TermService termService, Validator validator) {
		this.subjects = subjects;
		this.rooms = rooms;
		this.teachers = teachers;
		this.terms = terms;
		this.lessons = lessons;
		this.termService = termService;
		this.validator = validator;
	}

	/** 시트별로 추가하거나 수정한 개수. */
	record Result(Count subjects, Count rooms, Count teachers, Count classes, Count lessons) {
	}

	record Count(int created, int updated, int unchanged) {
	}

	Result run(UUID termId, ExcelReader reader, ExcelErrors errors) {
		termService.lockTerm(termId);
		return new Session(termId, reader, errors).run();
	}

	private static final class Counter {

		private int created;

		private int updated;

		private int unchanged;

		void update(boolean changed) {
			if (changed) {
				updated++;
			}
			else {
				unchanged++;
			}
		}

		Count count() {
			return new Count(created, updated, unchanged);
		}

	}

	/** 이름으로 자료를 찾는다. 같은 이름이 여럿이면 어느 것인지 알 수 없다. */
	private static final class Names {

		private final Map<String, List<UUID>> ids = new HashMap<>();

		/** 이미 오류를 알린 행의 이름. 이 이름을 쓰는 다른 행까지 오류로 표시하지 않는다. */
		private final Set<String> broken = new HashSet<>();

		void add(String name, UUID id) {
			ids.computeIfAbsent(key(name), ignored -> new ArrayList<>()).add(id);
		}

		List<UUID> find(String name) {
			return ids.getOrDefault(key(name), List.of());
		}

		private static String key(String name) {
			return name.replaceAll("\\s+", "");
		}

	}

	private final class Session {

		private final UUID termId;

		private final ExcelReader reader;

		private final ExcelErrors errors;

		private final Names subjectNames = new Names();

		private final Names roomNames = new Names();

		private final Names teacherNames = new Names();

		private final Names classNames = new Names();

		Session(UUID termId, ExcelReader reader, ExcelErrors errors) {
			this.termId = termId;
			this.reader = reader;
			this.errors = errors;
		}

		Result run() {
			Count subjectCount = importSubjects();
			Count roomCount = importRooms();
			Count teacherCount = importTeachers();
			Count classCount = importClasses();
			Count lessonCount = importLessons();
			errors.throwIfAny();
			return new Result(subjectCount, roomCount, teacherCount, classCount, lessonCount);
		}

		private Count importSubjects() {
			Counter counter = new Counter();
			Map<UUID, Subject> existing = new HashMap<>();
			subjects.list().forEach(subject -> {
				existing.put(subject.id(), subject);
				subjectNames.add(subject.name(), subject.id());
			});
			Set<String> seen = new HashSet<>();
			for (ExcelRow row : reader.rows(MasterDataSheets.SUBJECT_LIST)) {
				String name = row.require(MasterDataSheets.SUBJECT, errors);
				if (name == null || isRepeated(row, MasterDataSheets.SUBJECT, name, seen)) {
					continue;
				}
				String shortName = row.get(MasterDataSheets.SHORT_NAME);
				var input = new Subject.Input(name, shortName.isEmpty() ? name : shortName);
				if (!isValid(row, input, shortName.isEmpty() ? MasterDataSheets.SHORT_NAME : null)) {
					subjectNames.broken.add(Names.key(name));
					continue;
				}
				List<UUID> found = subjectNames.find(name);
				if (found.isEmpty()) {
					subjectNames.add(name, subjects.insert(input).id());
					counter.created++;
					continue;
				}
				Subject subject = existing.get(found.getFirst());
				boolean changed = !subject.name().equals(name) || !subject.shortName().equals(input.shortName());
				if (changed) {
					subjects.update(subject.id(), input);
				}
				counter.update(changed);
			}
			return counter.count();
		}

		private Count importRooms() {
			Counter counter = new Counter();
			Map<UUID, Room> existing = new HashMap<>();
			rooms.list().forEach(room -> {
				existing.put(room.id(), room);
				roomNames.add(room.name(), room.id());
			});
			Set<String> seen = new HashSet<>();
			for (ExcelRow row : reader.rows(MasterDataSheets.ROOMS)) {
				String name = row.require(MasterDataSheets.ROOM, errors);
				if (name == null || isRepeated(row, MasterDataSheets.ROOM, name, seen)) {
					continue;
				}
				String type = row.get(MasterDataSheets.TYPE);
				var input = new Room.Input(name, type.isEmpty() ? DEFAULT_ROOM_TYPE : type);
				if (!isValid(row, input, null)) {
					roomNames.broken.add(Names.key(name));
					continue;
				}
				List<UUID> found = roomNames.find(name);
				if (found.isEmpty()) {
					roomNames.add(name, rooms.insert(input).id());
					counter.created++;
					continue;
				}
				Room room = existing.get(found.getFirst());
				boolean changed = !room.name().equals(name) || !room.type().equals(input.type());
				if (changed) {
					rooms.update(room.id(), input);
				}
				counter.update(changed);
			}
			return counter.count();
		}

		private Count importTeachers() {
			Counter counter = new Counter();
			Map<UUID, Teacher> existing = new HashMap<>();
			teachers.list().forEach(teacher -> {
				existing.put(teacher.id(), teacher);
				teacherNames.add(teacher.displayName(), teacher.id());
			});
			Map<UUID, TeacherCondition> conditions = new HashMap<>();
			terms.teacherConditions(termId).forEach(condition -> conditions.put(condition.teacherId(), condition));
			Set<String> seen = new HashSet<>();
			for (ExcelRow row : reader.rows(MasterDataSheets.TEACHERS)) {
				String name = row.require(MasterDataSheets.NAME, errors);
				if (name == null) {
					continue;
				}
				String label = row.get(MasterDataSheets.LABEL).isEmpty() ? null : row.get(MasterDataSheets.LABEL);
				String displayName = Teacher.displayName(name, label);
				if (!seen.add(Names.key(displayName))) {
					errors.add(row, MasterDataSheets.LABEL, "이름이 같은 교사가 있습니다. '구분'에 서로 다른 표시를 적어 주세요.");
					continue;
				}
				List<UUID> found = teacherNames.find(displayName);
				if (found.size() > 1) {
					errors.add(row, MasterDataSheets.LABEL, "이름이 같은 교사가 이미 여러 명 등록되어 있습니다. 앱에서 먼저 구분을 정해 주세요.");
					continue;
				}
				List<UUID> subjectIds = resolve(row, MasterDataSheets.SUBJECTS, subjectNames, "과목");
				Integer maxDaily = row.optionalInt(MasterDataSheets.MAX_DAILY, 1, 10, errors);
				Integer maxConsecutive = row.optionalInt(MasterDataSheets.MAX_CONSECUTIVE, 1, 10, errors);
				var unavailable = SlotText.parse(row.get(MasterDataSheets.UNAVAILABLE));
				if (unavailable.isEmpty()) {
					errors.add(row, MasterDataSheets.UNAVAILABLE, "월1, 금5-7처럼 적어 주세요.");
				}
				Teacher teacher = found.isEmpty() ? null : existing.get(found.getFirst());
				var input = new Teacher.Input(name, label, teacher == null || teacher.active(), subjectIds);
				if (!isValid(row, input, null) || unavailable.isEmpty()) {
					teacherNames.broken.add(Names.key(displayName));
					continue;
				}
				UUID id;
				boolean changed = false;
				if (teacher == null) {
					id = teachers.insert(input);
					teacherNames.add(displayName, id);
				}
				else {
					id = teacher.id();
					changed = !new HashSet<>(teacher.subjectIds()).equals(new HashSet<>(subjectIds));
					if (changed) {
						teachers.update(id, input);
					}
				}
				var condition = new TeacherCondition(id, maxDaily, maxConsecutive, unavailable.get());
				if (!isSame(condition, conditions.get(id))) {
					terms.replaceTeacherCondition(termId, condition);
					changed = true;
				}
				if (teacher == null) {
					counter.created++;
				}
				else {
					counter.update(changed);
				}
			}
			return counter.count();
		}

		private Count importClasses() {
			Counter counter = new Counter();
			Map<UUID, SchoolClass> existing = new LinkedHashMap<>();
			terms.classes(termId).forEach(schoolClass -> {
				existing.put(schoolClass.id(), schoolClass);
				classNames.add(schoolClass.grade() + "-" + schoolClass.number(), schoolClass.id());
			});
			record Target(ExcelRow row, SchoolClass current, SchoolClass.Input input) {
			}
			List<Target> targets = new ArrayList<>();
			Set<String> seen = new HashSet<>();
			for (ExcelRow row : reader.rows(MasterDataSheets.CLASSES)) {
				Integer grade = row.requireInt(MasterDataSheets.GRADE, 1, 6, errors);
				Integer number = row.requireInt(MasterDataSheets.NUMBER, 1, 50, errors);
				if (grade == null || number == null) {
					continue;
				}
				String name = grade + "-" + number;
				if (isRepeated(row, MasterDataSheets.NUMBER, name, seen)) {
					continue;
				}
				UUID homeRoom = resolveOne(row, MasterDataSheets.HOME_ROOM, roomNames, "교실");
				List<UUID> found = classNames.find(name);
				targets.add(new Target(row, found.isEmpty() ? null : existing.get(found.getFirst()),
						new SchoolClass.Input(grade, number, homeRoom)));
			}
			// 두 학급의 교실을 서로 바꿀 수 있도록, 바뀌는 학급의 교실을 모두 비운 뒤 새로 정한다.
			Map<UUID, String> occupied = new HashMap<>();
			Set<UUID> inFile = new HashSet<>();
			targets.stream().filter(target -> target.current() != null).forEach(target -> inFile.add(target.current().id()));
			existing.values()
				.stream()
				.filter(schoolClass -> schoolClass.homeRoomId() != null && !inFile.contains(schoolClass.id()))
				.forEach(schoolClass -> occupied.put(schoolClass.homeRoomId(),
						schoolClass.grade() + "-" + schoolClass.number()));
			boolean valid = true;
			for (Target target : targets) {
				UUID room = target.input().homeRoomId();
				String name = target.input().grade() + "-" + target.input().number();
				String other = room == null ? null : occupied.putIfAbsent(room, name);
				if (other != null) {
					errors.add(target.row(), MasterDataSheets.HOME_ROOM, other + "의 학급 교실과 같습니다.");
					valid = false;
				}
			}
			if (!valid) {
				targets.stream()
					.filter(target -> target.current() == null)
					.forEach(target -> classNames.broken.add(target.input().grade() + "-" + target.input().number()));
				return counter.count();
			}
			List<Target> changed = targets.stream()
				.filter(target -> target.current() != null
						&& !Objects.equals(target.current().homeRoomId(), target.input().homeRoomId()))
				.toList();
			for (Target target : changed) {
				terms.updateClass(termId, target.current().id(),
						new SchoolClass.Input(target.input().grade(), target.input().number(), null));
			}
			for (Target target : targets) {
				if (target.current() == null) {
					SchoolClass created = terms.insertClass(termId, target.input());
					classNames.add(created.grade() + "-" + created.number(), created.id());
					counter.created++;
				}
				else {
					if (changed.contains(target)) {
						terms.updateClass(termId, target.current().id(), target.input());
					}
					counter.update(changed.contains(target));
				}
			}
			return counter.count();
		}

		private Count importLessons() {
			Counter counter = new Counter();
			List<Lesson> existing = lessons.list(termId);
			importClassLessons(existing.stream().filter(lesson -> !isMoving(lesson)).toList(), counter);
			importMovingLessons(existing.stream().filter(MasterDataImport::isMoving).toList(), counter);
			return counter.count();
		}

		private void importClassLessons(List<Lesson> existing, Counter counter) {
			record Entry(ExcelRow row, Lesson.Input input) {
			}
			Map<String, List<Entry>> entries = new LinkedHashMap<>();
			for (ExcelRow row : reader.rows(MasterDataSheets.LESSONS)) {
				UUID classId = requireOne(row, MasterDataSheets.CLASS, classNames, "학급");
				SectionInput section = section(row);
				Times times = times(row);
				if (classId == null || section == null || times == null) {
					continue;
				}
				entries.computeIfAbsent(classId + ":" + section.subjectId(), key -> new ArrayList<>())
					.add(new Entry(row, new Lesson.Input(null, List.of(classId), times.blocks(), List.of(section),
							times.fixedSlots())));
			}
			Map<String, List<Lesson>> existingByKey = new HashMap<>();
			existing.forEach(lesson -> existingByKey
				.computeIfAbsent(lesson.classIds().getFirst() + ":" + lesson.sections().getFirst().subjectId(),
						key -> new ArrayList<>())
				.add(lesson));
			entries.forEach((key, rows) -> {
				List<Lesson> candidates = new ArrayList<>(existingByKey.getOrDefault(key, List.of()));
				if (rows.size() == 1 && candidates.size() <= 1) {
					save(rows.getFirst().row(), candidates.isEmpty() ? null : candidates.getFirst(),
							rows.getFirst().input(), counter);
					return;
				}
				// 같은 학급과 과목의 수업이 여러 개면 교사로 구별한다.
				Set<Set<UUID>> seen = new HashSet<>();
				List<Entry> unmatched = new ArrayList<>();
				for (Entry entry : rows) {
					Set<UUID> teacherIds = Set.copyOf(entry.input().sections().getFirst().teacherIds());
					if (!seen.add(teacherIds)) {
						errors.add(entry.row(), MasterDataSheets.TEACHER, "학급, 과목, 교사가 모두 같은 행이 있습니다. 주당 시수를 한 행에 합쳐 주세요.");
						continue;
					}
					var match = candidates.stream()
						.filter(lesson -> Set.copyOf(lesson.sections().getFirst().teacherIds()).equals(teacherIds))
						.findFirst();
					if (match.isPresent()) {
						candidates.remove(match.get());
						save(entry.row(), match.get(), entry.input(), counter);
					}
					else {
						unmatched.add(entry);
					}
				}
				for (Entry entry : unmatched) {
					if (candidates.isEmpty()) {
						save(entry.row(), null, entry.input(), counter);
					}
					else {
						errors.add(entry.row(), MasterDataSheets.TEACHER,
								"이 학급에 같은 과목의 수업이 여러 개 있어 어느 수업인지 알 수 없습니다. 교사를 바꾸려면 앱에서 수정해 주세요.");
					}
				}
			});
		}

		private void importMovingLessons(List<Lesson> existing, Counter counter) {
			Map<String, List<ExcelRow>> groups = new LinkedHashMap<>();
			for (ExcelRow row : reader.rows(MasterDataSheets.MOVING)) {
				String name = row.require(MasterDataSheets.GROUP, errors);
				if (name != null) {
					groups.computeIfAbsent(name, key -> new ArrayList<>()).add(row);
				}
			}
			groups.forEach((name, rows) -> {
				ExcelRow first = rows.getFirst();
				boolean consistent = true;
				for (ExcelRow row : rows) {
					for (String column : List.of(MasterDataSheets.CLASS, MasterDataSheets.HOURS, MasterDataSheets.BLOCKS,
							MasterDataSheets.FIXED)) {
						if (!row.get(column).isEmpty() && !row.get(column).equals(first.get(column))) {
							errors.add(row, column, "같은 묶음의 첫 행(" + first.number() + "행)과 다릅니다.");
							consistent = false;
						}
					}
				}
				List<UUID> classIds = first.require(MasterDataSheets.CLASS, errors) == null ? null
						: resolve(first, MasterDataSheets.CLASS, classNames, "학급");
				Times times = times(first);
				List<SectionInput> sections = rows.stream().map(this::section).toList();
				if (!consistent || classIds == null || classIds.isEmpty() || times == null || sections.contains(null)) {
					return;
				}
				List<Lesson> found = existing.stream().filter(lesson -> name.equals(lesson.name())).toList();
				if (found.size() > 1) {
					errors.add(first, MasterDataSheets.GROUP, "이름이 같은 묶음이 이미 여러 개 등록되어 있습니다. 앱에서 이름을 바꿔 주세요.");
					return;
				}
				save(first, found.isEmpty() ? null : found.getFirst(),
						new Lesson.Input(name, classIds, times.blocks(), sections, times.fixedSlots()), counter);
			});
		}

		private void save(ExcelRow row, Lesson current, Lesson.Input input, Counter counter) {
			Lesson.Input target = input.name() != null || current == null ? input : new Lesson.Input(current.name(),
					input.classIds(), input.blocks(), input.sections(), input.fixedSlots());
			if (!isValid(row, target, null)) {
				return;
			}
			try {
				termService.validate(termId, target);
			}
			catch (ApiException ex) {
				errors.add(row, null, ex.getMessage());
				return;
			}
			if (current == null) {
				lessons.insert(termId, target);
				counter.created++;
				return;
			}
			boolean changed = !normalized(toInput(current)).equals(normalized(target));
			if (changed) {
				lessons.update(termId, current.id(), target);
			}
			counter.update(changed);
		}

		private SectionInput section(ExcelRow row) {
			UUID subjectId = requireOne(row, MasterDataSheets.SUBJECT, subjectNames, "과목");
			List<UUID> teacherIds = row.require(MasterDataSheets.TEACHER, errors) == null ? List.of()
					: resolve(row, MasterDataSheets.TEACHER, teacherNames, "교사");
			UUID roomId = resolveOne(row, MasterDataSheets.ROOM, roomNames, "교실");
			return subjectId == null || teacherIds.isEmpty() ? null : new SectionInput(subjectId, roomId, teacherIds);
		}

		private record Times(List<Integer> blocks, List<FixedSlot> fixedSlots) {
		}

		private Times times(ExcelRow row) {
			Integer hours = row.requireInt(MasterDataSheets.HOURS, 1, MAX_HOURS, errors);
			if (hours == null) {
				return null;
			}
			List<Integer> blocks = Collections.nCopies(hours, 1);
			String split = row.get(MasterDataSheets.BLOCKS).replaceAll("\\s+", "");
			if (!split.isEmpty()) {
				if (!split.matches("\\d{1,2}(\\+\\d{1,2})*")) {
					errors.add(row, MasterDataSheets.BLOCKS, "2+1처럼 적어 주세요.");
					return null;
				}
				blocks = java.util.Arrays.stream(split.split("\\+")).map(Integer::valueOf).toList();
				if (blocks.stream().mapToInt(Integer::intValue).sum() != hours) {
					errors.add(row, MasterDataSheets.BLOCKS, "나눈 시간의 합이 주당 시수 " + hours + "와 다릅니다.");
					return null;
				}
			}
			List<FixedSlot> fixedSlots = new ArrayList<>();
			List<String> parts = SlotText.split(row.get(MasterDataSheets.FIXED));
			if (parts.size() > blocks.size()) {
				errors.add(row, MasterDataSheets.FIXED, "고정 시간이 나눈 수업 수(" + blocks.size() + ")보다 많습니다.");
				return null;
			}
			for (int i = 0; i < parts.size(); i++) {
				if (parts.get(i).equals("-")) {
					continue;
				}
				List<Slot> slots = SlotText.parse(parts.get(i)).orElse(List.of());
				if (slots.size() != 1) {
					errors.add(row, MasterDataSheets.FIXED, "월3, -처럼 시작하는 교시만 적어 주세요.");
					return null;
				}
				fixedSlots.add(new FixedSlot(i, slots.getFirst().day(), slots.getFirst().period()));
			}
			return new Times(blocks, fixedSlots);
		}

		private UUID requireOne(ExcelRow row, String column, Names names, String kind) {
			return row.require(column, errors) == null ? null : resolveOne(row, column, names, kind);
		}

		private UUID resolveOne(ExcelRow row, String column, Names names, String kind) {
			List<UUID> found = resolve(row, column, names, kind);
			if (found.size() > 1) {
				errors.add(row, column, "하나만 적어 주세요.");
				return null;
			}
			return found.isEmpty() ? null : found.getFirst();
		}

		/** 쉼표로 나눈 이름을 모두 찾는다. 하나라도 찾지 못하면 오류를 기록하고 빈 목록을 반환한다. */
		private List<UUID> resolve(ExcelRow row, String column, Names names, String kind) {
			List<UUID> ids = new ArrayList<>();
			boolean complete = true;
			for (String name : SlotText.split(row.get(column))) {
				List<UUID> found = names.find(name);
				if (found.size() == 1) {
					ids.add(found.getFirst());
					continue;
				}
				complete = false;
				if (found.size() > 1) {
					errors.add(row, column, "'" + name + "' " + kind + "가 여러 개라 어느 것인지 알 수 없습니다.");
				}
				else if (!names.broken.contains(Names.key(name))) {
					boolean needsLabel = names == teacherNames
							&& names.ids.keySet().stream().anyMatch(key -> key.startsWith(Names.key(name) + "("));
					errors.add(row, column, needsLabel ? "'" + name + "'는 구분을 함께 적어 주세요. 예: " + name + "(구분)"
							: "등록되지 않은 " + kind + "입니다: " + name);
				}
			}
			return complete ? ids : List.of();
		}

		private boolean isRepeated(ExcelRow row, String column, String name, Set<String> seen) {
			if (seen.add(Names.key(name))) {
				return false;
			}
			errors.add(row, column, "같은 이름이 두 번 있습니다: " + name);
			return true;
		}

		/** 앱에서 입력할 때와 같은 길이와 범위 규칙을 적용한다. */
		private boolean isValid(ExcelRow row, Object input, String column) {
			var violations = validator.validate(input);
			violations.forEach(violation -> errors.add(row, column, violation.getMessage()));
			return violations.isEmpty();
		}

	}

	static boolean isMoving(Lesson lesson) {
		return lesson.classIds().size() > 1 || lesson.sections().size() > 1;
	}

	private static boolean isSame(TeacherCondition condition, TeacherCondition current) {
		if (current == null) {
			return condition.maxDailyLessons() == null && condition.maxConsecutiveLessons() == null
					&& condition.unavailable().isEmpty();
		}
		return Objects.equals(condition.maxDailyLessons(), current.maxDailyLessons())
				&& Objects.equals(condition.maxConsecutiveLessons(), current.maxConsecutiveLessons())
				&& new HashSet<>(condition.unavailable()).equals(new HashSet<>(current.unavailable()));
	}

	private static Lesson.Input toInput(Lesson lesson) {
		return new Lesson.Input(lesson.name(), lesson.classIds(), lesson.blocks(),
				lesson.sections()
					.stream()
					.map(section -> new SectionInput(section.subjectId(), section.roomId(), section.teacherIds()))
					.toList(),
				lesson.fixedSlots());
	}

	/** 순서만 다른 수업을 같은 것으로 비교할 수 있게 한다. */
	private static Lesson.Input normalized(Lesson.Input input) {
		return new Lesson.Input(input.name(), input.classIds().stream().sorted().toList(), input.blocks(),
				input.sections()
					.stream()
					.map(section -> new SectionInput(section.subjectId(), section.roomId(),
							section.teacherIds().stream().sorted().toList()))
					.toList(),
				input.fixedSlots().stream().sorted(Comparator.comparing(FixedSlot::block)).toList());
	}

}
