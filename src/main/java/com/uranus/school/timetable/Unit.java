package com.uranus.school.timetable;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import com.uranus.school.masterdata.Slot;

/**
 * 시간표에 한 번 놓이는 수업 조각. 주 3시간을 [2, 1]로 나눈 수업은 길이 2와 1인 조각 두 개가 된다.
 *
 * @param subjectKeys 같은 과목인지 비교하는 값. 이동수업 묶음은 묶음 전체를 한 과목처럼 다룬다.
 * @param at 시작 요일과 교시. 아직 놓지 않았으면 null이다.
 * @param fixedAt 기초 자료에서 시간을 고정한 수업의 위치. 고정하지 않았으면 null이다.
 * @param pinned 다시 편성할 때 움직이지 않는다.
 */
public record Unit(UUID id, UUID lessonId, int length, Set<UUID> classIds, Set<UUID> teacherIds, Set<UUID> roomIds,
		Set<String> subjectKeys, Slot at, Slot fixedAt, boolean pinned) {

	public Unit at(Slot slot) {
		return new Unit(id, lessonId, length, classIds, teacherIds, roomIds, subjectKeys, slot, fixedAt, pinned);
	}

	/** 놓인 수업이 차지하는 모든 교시. */
	List<Slot> slots() {
		return slotsFrom(at);
	}

	List<Slot> slotsFrom(Slot start) {
		return IntStream.range(0, length)
			.mapToObj(offset -> new Slot(start.day(), start.period() + offset))
			.toList();
	}

}
