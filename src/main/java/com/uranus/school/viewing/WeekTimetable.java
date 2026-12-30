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
	 */
	public record Day(LocalDate date, boolean inTerm, OffsetDateTime publishedAt, List<Period> periods, List<Lesson> lessons) {
	}

	/**
	 * 이어서 하는 수업 하나.
	 *
	 * @param lessonId 같은 수업인지 구분하는 값. 새 시간표를 공개해도 바뀌지 않는다.
	 * @param name 이동수업의 묶음 이름. 없으면 null이다.
	 * @param sections 이동수업이면 분반이 여러 개다. 순서는 바뀌지 않는다.
	 */
	public record Lesson(UUID id, UUID lessonId, int period, int length, String name, List<String> classes,
			List<Section> sections) {
	}

	/** room이 null이면 교실을 정하지 않았다. */
	public record Section(UUID subjectId, String subject, String shortName, String room, List<String> teachers) {
	}

	WeekTimetable mapTeachers(UnaryOperator<List<String>> change) {
		return new WeekTimetable(days.stream()
			.map(day -> new Day(day.date(), day.inTerm(), day.publishedAt(), day.periods(), day.lessons()
				.stream()
				.map(lesson -> new Lesson(lesson.id(), lesson.lessonId(), lesson.period(), lesson.length(), lesson.name(),
						lesson.classes(),
						lesson.sections()
							.stream()
							.map(section -> new Section(section.subjectId(), section.subject(), section.shortName(),
									section.room(), change.apply(section.teachers())))
							.toList()))
				.toList()))
			.toList());
	}

}
