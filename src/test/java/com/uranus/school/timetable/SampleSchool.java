package com.uranus.school.timetable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.masterdata.Slot;

/**
 * 실제 고등학교와 비슷한 자료. 3개 학년에 10학급씩이고 모든 학급의 주 34교시가 빈틈없이 찬다.
 * 2, 3학년은 5학급씩 묶어 이동수업을 하고, 과학실과 체육관을 함께 쓴다.
 */
final class SampleSchool {

	final List<Unit> units = new ArrayList<>();

	final Conditions conditions;

	private final Map<String, List<UUID>> teachers = new HashMap<>();

	private final Map<UUID, Integer> loads = new LinkedHashMap<>();

	private final Map<UUID, List<Integer>> periods = new HashMap<>();

	private final Map<UUID, Set<Slot>> unavailable = new HashMap<>();

	private final Random random;

	/** 같은 seed는 항상 같은 학교를 만든다. */
	SampleSchool(int classesPerGrade, long seed) {
		random = new Random(seed);
		List<UUID> labs = List.of(newId(), newId(), newId());
		List<UUID> gyms = List.of(newId(), newId(), newId());
		for (int grade = 1; grade <= 3; grade++) {
			List<UUID> classes = new ArrayList<>();
			for (int number = 0; number < classesPerGrade; number++) {
				UUID classId = newId();
				classes.add(classId);
				periods.put(classId, List.of(7, 7, 6, 7, 7));
				lesson("창체", List.of(classId), null, new Slot(3, 5), 2);
				lesson("체육", List.of(classId), gyms.get(number % 3), null, 1, 1);
				lesson("국어", List.of(classId), null, null, 1, 1, 1, 1);
				lesson("수학", List.of(classId), null, null, 1, 1, 1, 1);
				lesson("영어", List.of(classId), null, null, 1, 1, 1, 1);
				lesson("한국사", List.of(classId), null, null, 1, 1, 1);
				lesson("음악", List.of(classId), null, null, 2);
				lesson("정보", List.of(classId), null, null, 2, 1);
				lesson("진로", List.of(classId), null, null, 1);
				if (grade == 1) {
					lesson("과학", List.of(classId), labs.get(number % 3), null, 2, 1, 1);
					lesson("사회", List.of(classId), null, null, 1, 1, 1);
					lesson("한문", List.of(classId), null, null, 1, 1);
				}
			}
			if (grade > 1) {
				for (int from = 0; from < classesPerGrade; from += 5) {
					List<UUID> group = classes.subList(from, Math.min(from + 5, classesPerGrade));
					for (int band = 0; band < 3; band++) {
						moving(group, 1, 1, 1);
					}
				}
			}
		}
		// 교사 열 명 중 한 명은 금요일 오후에 수업할 수 없다.
		List<UUID> shuffled = new ArrayList<>(loads.keySet());
		Collections.shuffle(shuffled, random);
		shuffled.subList(0, shuffled.size() / 10)
			.forEach(teacher -> unavailable.put(teacher, Set.of(new Slot(5, 5), new Slot(5, 6), new Slot(5, 7))));
		conditions = new Conditions(periods, unavailable, 5, 3, Map.of(), Map.of());
	}

	private UUID newId() {
		return new UUID(random.nextLong(), random.nextLong());
	}

	private void lesson(String subject, List<UUID> classes, UUID room, Slot fixed, int... blocks) {
		UUID lessonId = newId();
		int hours = java.util.Arrays.stream(blocks).sum();
		UUID teacher = fixed != null ? newId() : teacher(subject, hours);
		loads.merge(teacher, hours, Integer::sum);
		for (int length : blocks) {
			units.add(new Unit(newId(), lessonId, length, Set.copyOf(classes), Set.of(teacher),
					room == null ? Set.of() : Set.of(room), Set.of(classes.getFirst() + subject), fixed, fixed,
					fixed != null));
		}
	}

	private void moving(List<UUID> classes, int... blocks) {
		UUID lessonId = newId();
		Set<UUID> sectionTeachers = new LinkedHashSet<>();
		for (int section = 0; section < classes.size(); section++) {
			sectionTeachers.add(teacher("선택" + section, blocks.length));
		}
		sectionTeachers.forEach(teacher -> loads.merge(teacher, blocks.length, Integer::sum));
		for (int length : blocks) {
			units.add(new Unit(newId(), lessonId, length, Set.copyOf(classes), sectionTeachers, Set.of(),
					Set.of(lessonId.toString()), null, null, false));
		}
	}

	/**
	 * 한 교사가 주 18시간까지 맡는다. 2시간 연속 수업만 있는 음악은 14시간까지다. 그보다 많으면 불가 시간이 있는 교사의
	 * 연속 수업 제한을 지킬 수 없다.
	 */
	private UUID teacher(String subject, int hours) {
		List<UUID> candidates = teachers.computeIfAbsent(subject, key -> new ArrayList<>());
		int limit = subject.equals("음악") ? 14 : 18;
		for (UUID teacher : candidates) {
			if (loads.getOrDefault(teacher, 0) + hours <= limit) {
				return teacher;
			}
		}
		UUID teacher = newId();
		candidates.add(teacher);
		return teacher;
	}

}
