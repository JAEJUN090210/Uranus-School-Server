package com.uranus.school.masterdata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.uranus.school.excel.ExcelWriter;

/** 등록된 기초 자료를 채운 엑셀 양식을 만든다. 학교 범위에서 호출해야 한다. */
@Component
class MasterDataExport {

	private final SubjectRepository subjects;

	private final RoomRepository rooms;

	private final TeacherRepository teachers;

	private final TermRepository terms;

	private final LessonRepository lessons;

	MasterDataExport(SubjectRepository subjects, RoomRepository rooms, TeacherRepository teachers,
			TermRepository terms, LessonRepository lessons) {
		this.subjects = subjects;
		this.rooms = rooms;
		this.teachers = teachers;
		this.terms = terms;
		this.lessons = lessons;
	}

	ExcelWriter write(UUID termId) {
		Map<UUID, String> names = new HashMap<>();
		List<Subject> subjectList = subjects.list();
		List<Room> roomList = rooms.list();
		List<Teacher> teacherList = teachers.list();
		List<SchoolClass> classList = terms.classes(termId);
		subjectList.forEach(subject -> names.put(subject.id(), subject.name()));
		roomList.forEach(room -> names.put(room.id(), room.name()));
		teacherList.forEach(teacher -> names.put(teacher.id(), teacher.displayName()));
		classList.forEach(schoolClass -> names.put(schoolClass.id(), schoolClass.grade() + "-" + schoolClass.number()));
		Map<UUID, TeacherCondition> conditions = terms.teacherConditions(termId)
			.stream()
			.collect(Collectors.toMap(TeacherCondition::teacherId, condition -> condition));

		ExcelWriter writer = new ExcelWriter();
		writer.lines("안내", MasterDataSheets.GUIDE);
		writer.table(MasterDataSheets.TEACHERS, teacherList.stream().filter(Teacher::active).map(teacher -> {
			var condition = conditions.getOrDefault(teacher.id(),
					new TeacherCondition(teacher.id(), null, null, List.of()));
			return row(teacher.name(), teacher.label(), join(teacher.subjectIds(), names), condition.maxDailyLessons(),
					condition.maxConsecutiveLessons(), SlotText.format(condition.unavailable()));
		}).toList());
		writer.table(MasterDataSheets.SUBJECT_LIST,
				subjectList.stream().map(subject -> row(subject.name(), subject.shortName())).toList());
		writer.table(MasterDataSheets.ROOMS, roomList.stream().map(room -> row(room.name(), room.type())).toList());
		writer.table(MasterDataSheets.CLASSES,
				classList.stream()
					.map(schoolClass -> row(schoolClass.grade(), schoolClass.number(),
							names.get(schoolClass.homeRoomId())))
					.toList());
		List<Lesson> lessonList = lessons.list(termId);
		writer.table(MasterDataSheets.LESSONS, lessonList.stream().filter(lesson -> !MasterDataImport.isMoving(lesson))
			.sorted(java.util.Comparator.comparing((Lesson lesson) -> classOrder(lesson, classList))
				.thenComparing(lesson -> names.get(lesson.sections().getFirst().subjectId())))
			.map(lesson -> {
				Lesson.Section section = lesson.sections().getFirst();
				return row(names.get(lesson.classIds().getFirst()), names.get(section.subjectId()),
						join(section.teacherIds(), names), hours(lesson), blocks(lesson), names.get(section.roomId()),
						fixed(lesson));
			})
			.toList());
		List<List<String>> moving = new ArrayList<>();
		lessonList.stream().filter(MasterDataImport::isMoving).forEach(lesson -> {
			for (Lesson.Section section : lesson.sections()) {
				moving.add(row(lesson.name(), join(lesson.classIds(), names), hours(lesson), blocks(lesson),
						fixed(lesson), names.get(section.subjectId()), join(section.teacherIds(), names),
						names.get(section.roomId())));
			}
		});
		writer.table(MasterDataSheets.MOVING, moving);
		return writer;
	}

	private static int classOrder(Lesson lesson, List<SchoolClass> classes) {
		for (int i = 0; i < classes.size(); i++) {
			if (classes.get(i).id().equals(lesson.classIds().getFirst())) {
				return i;
			}
		}
		return classes.size();
	}

	private static int hours(Lesson lesson) {
		return lesson.blocks().stream().mapToInt(Integer::intValue).sum();
	}

	private static String blocks(Lesson lesson) {
		boolean allSingle = lesson.blocks().stream().allMatch(length -> length == 1);
		return allSingle ? "" : lesson.blocks().stream().map(String::valueOf).collect(Collectors.joining("+"));
	}

	private static String fixed(Lesson lesson) {
		if (lesson.fixedSlots().isEmpty()) {
			return "";
		}
		List<String> parts = new ArrayList<>(Collections.nCopies(lesson.blocks().size(), "-"));
		lesson.fixedSlots().forEach(slot -> parts.set(slot.block(), SlotText.format(new Slot(slot.day(), slot.period()))));
		return String.join(", ", parts);
	}

	private static String join(List<UUID> ids, Map<UUID, String> names) {
		return ids.stream().map(names::get).collect(Collectors.joining(", "));
	}

	private static List<String> row(Object... values) {
		List<String> row = new ArrayList<>();
		for (Object value : values) {
			row.add(value == null ? "" : value.toString());
		}
		return row;
	}

}
