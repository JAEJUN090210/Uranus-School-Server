package com.uranus.school.timetable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import com.uranus.school.masterdata.Slot;

/**
 * 편성할 때 지켜야 하는 학교와 학기의 조건.
 *
 * @param periodsByClass 학급별 월~금 교시 수. 일과를 정하지 않은 학년의 학급은 없다.
 */
public record Conditions(Map<UUID, List<Integer>> periodsByClass, Map<UUID, Set<Slot>> unavailable,
		int defaultMaxDaily, int defaultMaxConsecutive, Map<UUID, Integer> maxDaily,
		Map<UUID, Integer> maxConsecutive) {

	private static final int DAYS = 5;

	int periods(UUID classId, int day) {
		List<Integer> days = periodsByClass.get(classId);
		return days == null ? 0 : days.get(day - 1);
	}

	int weeklyPeriods(UUID classId) {
		return periodsByClass.getOrDefault(classId, List.of()).stream().mapToInt(Integer::intValue).sum();
	}

	boolean isUnavailable(UUID teacherId, Slot slot) {
		return unavailable.getOrDefault(teacherId, Set.of()).contains(slot);
	}

	public int maxDaily(UUID teacherId) {
		return maxDaily.getOrDefault(teacherId, defaultMaxDaily);
	}

	public int maxConsecutive(UUID teacherId) {
		return maxConsecutive.getOrDefault(teacherId, defaultMaxConsecutive);
	}

	/** 교사가 일주일에 맡을 수 있는 최대 수업 수. */
	int weeklyCapacity(UUID teacherId) {
		int capacity = 0;
		for (int day = 1; day <= DAYS; day++) {
			int available = 0;
			for (int period = 1; period <= longestDay(day); period++) {
				if (!isUnavailable(teacherId, new Slot(day, period))) {
					available++;
				}
			}
			capacity += Math.min(available, maxDaily(teacherId));
		}
		return capacity;
	}

	int weeklyRoomCapacity() {
		return IntStream.rangeClosed(1, DAYS).map(this::longestDay).sum();
	}

	private int longestDay(int day) {
		return periodsByClass.values().stream().mapToInt(days -> days.get(day - 1)).max().orElse(0);
	}

	/** 다른 수업을 생각하지 않을 때 이 수업을 시작할 수 있는 모든 위치. */
	public List<Slot> possibleStarts(Unit unit) {
		List<Slot> starts = new ArrayList<>();
		for (int day = 1; day <= DAYS; day++) {
			int currentDay = day;
			int last = unit.classIds().stream().mapToInt(id -> periods(id, currentDay)).min().orElse(0);
			for (int period = 1; period + unit.length() - 1 <= last; period++) {
				Slot start = new Slot(day, period);
				boolean available = unit.slotsFrom(start)
					.stream()
					.noneMatch(slot -> unit.teacherIds().stream().anyMatch(id -> isUnavailable(id, slot)));
				if (available) {
					starts.add(start);
				}
			}
		}
		return starts;
	}

}
