package com.uranus.school.timetable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.uranus.school.masterdata.Slot;
import com.uranus.school.masterdata.TermRepository;
import com.uranus.school.school.SchoolRepository;
import com.uranus.school.school.SchoolSettings;

/** 기초 자료에서 편성 조건을 읽는다. 학교 범위에서 호출해야 한다. */
@Component
class ConditionsLoader {

	private final TermRepository terms;

	private final SchoolRepository schools;

	ConditionsLoader(TermRepository terms, SchoolRepository schools) {
		this.terms = terms;
		this.schools = schools;
	}

	Conditions load(UUID schoolId, UUID termId) {
		Map<Integer, List<Integer>> periodsByGrade = new HashMap<>();
		terms.schedule(termId).grades().forEach(grade -> periodsByGrade.put(grade.grade(), grade.periodsByDay()));
		Map<UUID, List<Integer>> periodsByClass = new HashMap<>();
		terms.classes(termId).forEach(schoolClass -> {
			if (periodsByGrade.containsKey(schoolClass.grade())) {
				periodsByClass.put(schoolClass.id(), periodsByGrade.get(schoolClass.grade()));
			}
		});
		Map<UUID, Set<Slot>> unavailable = new HashMap<>();
		Map<UUID, Integer> maxDaily = new HashMap<>();
		Map<UUID, Integer> maxConsecutive = new HashMap<>();
		terms.teacherConditions(termId).forEach(condition -> {
			unavailable.put(condition.teacherId(), new HashSet<>(condition.unavailable()));
			if (condition.maxDailyLessons() != null) {
				maxDaily.put(condition.teacherId(), condition.maxDailyLessons());
			}
			if (condition.maxConsecutiveLessons() != null) {
				maxConsecutive.put(condition.teacherId(), condition.maxConsecutiveLessons());
			}
		});
		SchoolSettings settings = schools.settings(schoolId);
		return new Conditions(periodsByClass, unavailable, settings.maxDailyLessons(), settings.maxConsecutiveLessons(),
				maxDaily, maxConsecutive);
	}

}
