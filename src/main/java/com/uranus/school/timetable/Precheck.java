package com.uranus.school.timetable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.timetable.Issue.Type;

/**
 * 편성을 시작하기 전에 기초 자료만 보고 알 수 있는 문제를 찾는다.
 *
 * @param errors 하나라도 있으면 편성할 수 없다.
 * @param warnings 편성할 수는 있지만 확인이 필요하다.
 */
record Precheck(List<Issue> errors, List<Issue> warnings) {

	static Precheck run(List<Unit> units, Conditions conditions, Set<UUID> classIds, Set<UUID> inactiveTeacherIds) {
		List<Issue> errors = new ArrayList<>();
		List<Issue> warnings = new ArrayList<>();
		if (units.isEmpty()) {
			errors.add(Issue.of(Type.NO_LESSONS, null, List.of()));
		}
		var lessonsByClass = TimetableChecker.group(units, Unit::classIds);
		for (UUID classId : classIds) {
			if (!conditions.periodsByClass().containsKey(classId)) {
				errors.add(Issue.of(Type.NO_SCHEDULE, null, List.of()).forClass(classId));
				continue;
			}
			int total = total(lessonsByClass.getOrDefault(classId, List.of()));
			int limit = conditions.weeklyPeriods(classId);
			if (total > limit) {
				errors.add(Issue.of(Type.CLASS_OVERBOOKED, null, List.of()).forClass(classId).amounts(total, limit));
			}
			else if (total < limit) {
				warnings.add(
						Issue.of(Type.CLASS_HAS_EMPTY_PERIODS, null, List.of()).forClass(classId).amounts(total, limit));
			}
		}
		TimetableChecker.group(units, Unit::teacherIds).forEach((teacherId, lessons) -> {
			int limit = conditions.weeklyCapacity(teacherId);
			if (total(lessons) > limit) {
				errors.add(Issue.of(Type.TEACHER_OVERBOOKED, null, List.of())
					.forTeacher(teacherId)
					.amounts(total(lessons), limit));
			}
			if (inactiveTeacherIds.contains(teacherId)) {
				errors.add(withoutBlocks(Issue.of(Type.INACTIVE_TEACHER, null, lessons)).forTeacher(teacherId));
			}
		});
		TimetableChecker.group(units, Unit::roomIds).forEach((roomId, lessons) -> {
			int limit = conditions.weeklyRoomCapacity();
			if (total(lessons) > limit) {
				errors.add(
						Issue.of(Type.ROOM_OVERBOOKED, null, List.of()).forRoom(roomId).amounts(total(lessons), limit));
			}
		});
		units.stream()
			.filter(unit -> !unit.pinned() && conditions.possibleStarts(unit).isEmpty())
			.map(unit -> withoutBlocks(Issue.of(Type.NO_POSSIBLE_START, null, List.of(unit))))
			.distinct()
			.forEach(errors::add);
		// 고정한 수업끼리 부딪히면 자동 편성으로 해결할 수 없다.
		TimetableChecker.violations(units.stream().filter(Unit::pinned).toList(), conditions)
			.forEach(issue -> errors.add(withoutBlocks(issue)));
		return new Precheck(errors, warnings);
	}

	private static int total(List<Unit> units) {
		return units.stream().mapToInt(Unit::length).sum();
	}

	/** 저장하지 않은 수업 조각의 id는 의미가 없다. */
	private static Issue withoutBlocks(Issue issue) {
		return new Issue(issue.type(), issue.slot(), List.of(), issue.lessonIds(), issue.classId(), issue.teacherId(),
				issue.roomId(), issue.actual(), issue.limit());
	}

}
