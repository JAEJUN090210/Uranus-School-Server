package com.uranus.school.timetable;

import java.util.List;
import java.util.UUID;

import com.uranus.school.masterdata.Slot;

/**
 * 시간표나 기초 자료의 문제. 이름은 앱이 id로 찾아 보여준다.
 *
 * @param slot 문제가 생긴 시간. 특정 시간의 문제가 아니면 null이다.
 * @param actual 실제 값. 예: 하루 수업 수
 * @param limit 넘은 제한이나 채워야 하는 값
 */
public record Issue(Type type, Slot slot, List<UUID> blockIds, List<UUID> lessonIds, UUID classId, UUID teacherId,
		UUID roomId, Integer actual, Integer limit) {

	public enum Type {

		// 시간표를 공개할 수 없는 문제
		UNPLACED, CLASS_OVERLAP, TEACHER_OVERLAP, ROOM_OVERLAP, OUTSIDE_SCHEDULE, TEACHER_UNAVAILABLE, FIXED_MOVED,
		TEACHER_DAILY_LIMIT, TEACHER_CONSECUTIVE_LIMIT,
		// 공개할 수는 있는 문제
		SUBJECT_REPEATED_IN_DAY, TEACHER_UNBALANCED, SUBJECT_ALWAYS_SAME_PERIOD,
		// 편성하기 전 기초 자료의 문제
		NO_LESSONS, NO_SCHEDULE, CLASS_OVERBOOKED, TEACHER_OVERBOOKED, ROOM_OVERBOOKED, NO_POSSIBLE_START,
		INACTIVE_TEACHER, CLASS_HAS_EMPTY_PERIODS

	}

	static Issue of(Type type, Slot slot, List<Unit> units) {
		return new Issue(type, slot, units.stream().map(Unit::id).toList(),
				units.stream().map(Unit::lessonId).distinct().toList(), null, null, null, null, null);
	}

	Issue forClass(UUID id) {
		return new Issue(type, slot, blockIds, lessonIds, id, teacherId, roomId, actual, limit);
	}

	Issue forTeacher(UUID id) {
		return new Issue(type, slot, blockIds, lessonIds, classId, id, roomId, actual, limit);
	}

	Issue forRoom(UUID id) {
		return new Issue(type, slot, blockIds, lessonIds, classId, teacherId, id, actual, limit);
	}

	Issue amounts(int actual, int limit) {
		return new Issue(type, slot, blockIds, lessonIds, classId, teacherId, roomId, actual, limit);
	}

}
