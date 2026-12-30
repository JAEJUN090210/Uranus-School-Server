package com.uranus.school.viewing;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

import com.uranus.school.masterdata.Schedule.Period;

/** 월요일부터 금요일까지의 공개된 시간표. */
public record WeekTimetable(List<Day> days) {

	/**
	 * @param inTerm 학기 중인 날인지. 학기 중인데 publishedAt이 null이면 아직 공개한 시간표가 없다.
	 * @param publishedAt 이 날 적용되는 시간표를 공개한 때
	 * @param periods 이 날 수업하는 교시의 시각
	 * @param removed 원래 이 날 하는 수업이지만 하지 않는 수업. 교체로 다른 때 하거나(movedTo), 교사의 시간표라면 보강으로 다른
	 * 교사가 맡았다.
	 */
	public record Day(LocalDate date, boolean inTerm, OffsetDateTime publishedAt, List<Period> periods,
			List<Lesson> lessons, List<Lesson> removed) {
	}

	/**
	 * 이어서 하는 수업 하나.
	 *
	 * @param id 주간 시간표에 있는 수업의 id. 교체로 옮기면 한 주에 같은 id가 두 번 나올 수 있다.
	 * @param lessonId 같은 수업인지 구분하는 값. 새 시간표를 공개해도 바뀌지 않는다.
	 * @param name 이동수업의 묶음 이름. 없으면 null이다.
	 * @param movedFrom 교체로 옮겨 온 수업의 원래 때, 아니면 null
	 * @param movedTo 교체로 옮겨 간 때, 아니면 null. removed에만 있다.
	 * @param sections 이동수업이면 분반이 여러 개다. 순서는 바뀌지 않는다.
	 */
	public record Lesson(UUID id, UUID lessonId, int period, int length, String name, List<String> classes,
			Time movedFrom, Time movedTo, List<Section> sections) {
	}

	public record Time(LocalDate date, int period) {
	}

	/**
	 * room이 null이면 교실을 정하지 않았다.
	 *
	 * @param teachers 그 날 실제로 수업하는 교사
	 * @param originalTeachers 보강이면 원래 담당 교사, 아니면 null
	 */
	public record Section(UUID subjectId, String subject, String shortName, String room, List<String> teachers,
			List<String> originalTeachers) {

		Section mapTeachers(UnaryOperator<List<String>> change) {
			return new Section(subjectId, subject, shortName, room, change.apply(teachers),
					originalTeachers == null ? null : change.apply(originalTeachers));
		}

	}

	WeekTimetable mapTeachers(UnaryOperator<List<String>> change) {
		return new WeekTimetable(days.stream()
			.map(day -> new Day(day.date(), day.inTerm(), day.publishedAt(), day.periods(),
					mapTeachers(day.lessons(), change), mapTeachers(day.removed(), change)))
			.toList());
	}

	private static List<Lesson> mapTeachers(List<Lesson> lessons, UnaryOperator<List<String>> change) {
		return lessons.stream()
			.map(lesson -> new Lesson(lesson.id(), lesson.lessonId(), lesson.period(), lesson.length(), lesson.name(),
					lesson.classes(), lesson.movedFrom(), lesson.movedTo(),
					lesson.sections().stream().map(section -> section.mapTeachers(change)).toList()))
			.toList();
	}

}
