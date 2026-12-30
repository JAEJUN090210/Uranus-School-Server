package com.uranus.school.timetable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

import com.uranus.school.masterdata.Slot;
import com.uranus.school.timetable.Issue.Type;

/** 시간표가 조건을 지키는지 검사한다. 자동 편성 결과와 직접 고친 시간표를 같은 기준으로 본다. */
final class TimetableChecker {

	private static final int DAYS = 5;

	/** 교사의 가장 많은 날과 적은 날의 수업 수 차이가 이만큼이면 고르지 않다고 본다. */
	private static final int UNBALANCED_GAP = 4;

	private TimetableChecker() {
	}

	/** 하나라도 있으면 공개할 수 없는 문제. */
	static List<Issue> violations(List<Unit> units, Conditions conditions) {
		List<Issue> issues = new ArrayList<>();
		for (Unit unit : units) {
			if (unit.at() == null) {
				issues.add(Issue.of(Type.UNPLACED, null, List.of(unit)));
			}
			else if (unit.fixedAt() != null && !unit.fixedAt().equals(unit.at())) {
				issues.add(Issue.of(Type.FIXED_MOVED, unit.at(), List.of(unit)));
			}
		}
		List<Unit> placed = units.stream().filter(unit -> unit.at() != null).toList();
		for (Unit unit : placed) {
			for (Slot slot : unit.slots()) {
				unit.classIds()
					.stream()
					.filter(id -> slot.period() > conditions.periods(id, slot.day()))
					.forEach(id -> issues.add(Issue.of(Type.OUTSIDE_SCHEDULE, slot, List.of(unit)).forClass(id)));
				unit.teacherIds()
					.stream()
					.filter(id -> conditions.isUnavailable(id, slot))
					.forEach(id -> issues.add(Issue.of(Type.TEACHER_UNAVAILABLE, slot, List.of(unit)).forTeacher(id)));
			}
		}
		addOverlaps(issues, placed, Type.CLASS_OVERLAP, Unit::classIds, Issue::forClass);
		addOverlaps(issues, placed, Type.TEACHER_OVERLAP, Unit::teacherIds, Issue::forTeacher);
		addOverlaps(issues, placed, Type.ROOM_OVERLAP, Unit::roomIds, Issue::forRoom);
		group(placed, Unit::teacherIds).forEach((teacherId, lessons) -> byDay(lessons).forEach((day, inDay) -> {
			Set<Integer> periods = new LinkedHashSet<>();
			inDay.forEach(unit -> unit.slots().forEach(slot -> periods.add(slot.period())));
			int total = inDay.stream().mapToInt(Unit::length).sum();
			int longest = longestRun(periods);
			if (total > conditions.maxDaily(teacherId)) {
				issues.add(Issue.of(Type.TEACHER_DAILY_LIMIT, new Slot(day, null), inDay)
					.forTeacher(teacherId)
					.amounts(total, conditions.maxDaily(teacherId)));
			}
			if (longest > conditions.maxConsecutive(teacherId)) {
				issues.add(Issue.of(Type.TEACHER_CONSECUTIVE_LIMIT, new Slot(day, null), inDay)
					.forTeacher(teacherId)
					.amounts(longest, conditions.maxConsecutive(teacherId)));
			}
		}));
		return issues;
	}

	/** 공개할 수는 있지만 살펴보면 좋은 문제. */
	static List<Issue> warnings(List<Unit> units) {
		List<Issue> issues = new ArrayList<>();
		List<Unit> placed = units.stream().filter(unit -> unit.at() != null).toList();
		group(placed, Unit::subjectKeys).forEach((subject, lessons) -> {
			byDay(lessons).forEach((day, inDay) -> {
				if (inDay.size() > 1) {
					issues.add(Issue.of(Type.SUBJECT_REPEATED_IN_DAY, new Slot(day, null), inDay));
				}
			});
			if (lessons.size() > 1 && lessons.stream().map(unit -> unit.at().period()).distinct().count() == 1) {
				issues.add(Issue.of(Type.SUBJECT_ALWAYS_SAME_PERIOD, null, lessons));
			}
		});
		group(placed, Unit::teacherIds).forEach((teacherId, lessons) -> {
			Map<Integer, List<Unit>> days = byDay(lessons);
			List<Integer> loads = java.util.stream.IntStream.rangeClosed(1, DAYS)
				.mapToObj(day -> days.getOrDefault(day, List.of()).stream().mapToInt(Unit::length).sum())
				.toList();
			int gap = Collections.max(loads) - Collections.min(loads);
			if (gap >= UNBALANCED_GAP) {
				issues.add(Issue.of(Type.TEACHER_UNBALANCED, null, lessons)
					.forTeacher(teacherId)
					.amounts(gap, UNBALANCED_GAP - 1));
			}
		});
		return issues;
	}

	/**
	 * 수업을 놓을 수 있는 자리인지 확인한 결과.
	 *
	 * @param conflictingBlockIds 이 자리에서 학급, 교사, 교실이 겹치는 수업
	 */
	record Option(Slot slot, Set<Type> problems, List<UUID> conflictingBlockIds) {
	}

	/** 학급의 일과 안에 있는 모든 자리에 대해, 수업을 옮기면 생기는 문제를 알려준다. */
	static List<Option> options(List<Unit> units, Unit moving, Conditions conditions) {
		List<Unit> others = units.stream()
			.filter(unit -> unit.at() != null && !unit.id().equals(moving.id()) && sharesResource(unit, moving))
			.toList();
		List<Option> options = new ArrayList<>();
		for (int day = 1; day <= DAYS; day++) {
			int currentDay = day;
			int last = moving.classIds().stream().mapToInt(id -> conditions.periods(id, currentDay)).min().orElse(0);
			for (int period = 1; period + moving.length() - 1 <= last; period++) {
				Unit moved = moving.at(new Slot(day, period));
				List<Unit> together = new ArrayList<>(others);
				together.add(moved);
				Set<Type> problems = EnumSet.noneOf(Type.class);
				violations(together, conditions).stream()
					.filter(issue -> issue.blockIds().contains(moved.id()))
					.forEach(issue -> problems.add(issue.type()));
				options.add(new Option(moved.at(), problems,
						others.stream()
							.filter(unit -> !Collections.disjoint(unit.slots(), moved.slots()))
							.map(Unit::id)
							.toList()));
			}
		}
		return options;
	}

	private static boolean sharesResource(Unit a, Unit b) {
		return !Collections.disjoint(a.classIds(), b.classIds()) || !Collections.disjoint(a.teacherIds(), b.teacherIds())
				|| !Collections.disjoint(a.roomIds(), b.roomIds());
	}

	private static void addOverlaps(List<Issue> issues, List<Unit> units, Type type,
			Function<Unit, Set<UUID>> resources, BiFunction<Issue, UUID, Issue> target) {
		group(units, resources).forEach((id, lessons) -> {
			Map<Slot, List<Unit>> slots = new LinkedHashMap<>();
			lessons.forEach(unit -> unit.slots().forEach(slot -> add(slots, slot, unit)));
			slots.forEach((slot, together) -> {
				if (together.size() > 1) {
					issues.add(target.apply(Issue.of(type, slot, together), id));
				}
			});
		});
	}

	private static int longestRun(Set<Integer> periods) {
		int longest = 0;
		for (int period : periods) {
			int length = 1;
			while (periods.contains(period + length)) {
				length++;
			}
			longest = Math.max(longest, length);
		}
		return longest;
	}

	static <K> Map<K, List<Unit>> group(Collection<Unit> units, Function<Unit, Set<K>> keys) {
		Map<K, List<Unit>> groups = new LinkedHashMap<>();
		units.forEach(unit -> keys.apply(unit).forEach(key -> add(groups, key, unit)));
		return groups;
	}

	private static Map<Integer, List<Unit>> byDay(List<Unit> units) {
		Map<Integer, List<Unit>> days = new TreeMap<>();
		units.forEach(unit -> add(days, unit.at().day(), unit));
		return days;
	}

	private static <K> void add(Map<K, List<Unit>> map, K key, Unit unit) {
		map.computeIfAbsent(key, ignored -> new ArrayList<>()).add(unit);
	}

}
