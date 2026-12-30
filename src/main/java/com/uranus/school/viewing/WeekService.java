package com.uranus.school.viewing;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.masterdata.Schedule;
import com.uranus.school.masterdata.Schedule.Period;
import com.uranus.school.masterdata.TermRepository;
import com.uranus.school.viewing.ViewingRepository.Applied;
import com.uranus.school.viewing.ViewingRepository.DayLessons;
import com.uranus.school.viewing.WeekTimetable.Day;
import com.uranus.school.viewing.WeekTimetable.Lesson;

import org.springframework.stereotype.Service;

/** 공개된 시간표를 한 주씩 보여준다. 학교 범위에서 호출해야 한다. */
@Service
class WeekService {

	private static final Clock CLOCK = Clock.system(ZoneId.of("Asia/Seoul"));

	private static final int DAYS = 5;

	private final ViewingRepository viewing;

	private final TermRepository terms;

	WeekService(ViewingRepository viewing, TermRepository terms) {
		this.viewing = viewing;
		this.terms = terms;
	}

	record ClassName(int grade, int number) {
	}

	/** 고를 수 있는 학급. 방학에는 다가올 학기의 학급을 보여준다. */
	List<ClassName> classes() {
		return viewing.nearestTerm(LocalDate.now(CLOCK))
			.map(terms::classes)
			.orElse(List.of())
			.stream()
			.map(item -> new ClassName(item.grade(), item.number()))
			.toList();
	}

	/** date가 속한 주의 월요일부터 금요일까지. date가 null이면 이번 주다. */
	WeekTimetable week(Target target, LocalDate date, boolean withLabel) {
		LocalDate monday = (date == null ? LocalDate.now(CLOCK) : date)
			.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		Map<LocalDate, Applied> applied = viewing.applied(monday, monday.plusDays(DAYS - 1))
			.stream()
			.collect(Collectors.toMap(Applied::date, item -> item));
		List<UUID> termIds = applied.values().stream().map(Applied::termId).distinct().toList();
		if (!termIds.isEmpty() && !viewing.exists(target, termIds)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		Map<LocalDate, DayLessons> lessons = viewing.lessons(monday, monday.plusDays(DAYS - 1), target, withLabel);
		Map<UUID, Schedule> schedules = new HashMap<>();
		return new WeekTimetable(Stream.iterate(monday, day -> day.plusDays(1)).limit(DAYS).map(day -> {
			Applied item = applied.get(day);
			if (item == null || item.timetableId() == null) {
				return new Day(day, item != null, null, List.of(), List.of(), List.of());
			}
			DayLessons today = lessons.getOrDefault(day, DayLessons.NONE);
			Schedule schedule = schedules.computeIfAbsent(item.termId(), terms::schedule);
			return new Day(day, true, item.publishedAt(),
					periods(schedule, target, day.getDayOfWeek().getValue(), today.lessons()), today.lessons(),
					today.removed());
		}).toList());
	}

	/** 학급은 그 학년의 교시까지, 교사와 교실은 가장 늦게 끝나는 학년의 교시까지 보여준다. */
	private static List<Period> periods(Schedule schedule, Target target, int day, List<Lesson> lessons) {
		int bySchedule = schedule.grades()
			.stream()
			.filter(grade -> !(target instanceof Target.OfClass(int own, _)) || grade.grade() == own)
			.mapToInt(grade -> grade.periodsByDay().get(day - 1))
			.max()
			.orElse(0);
		int byLessons = lessons.stream().mapToInt(lesson -> lesson.period() + lesson.length() - 1).max().orElse(0);
		return schedule.periods()
			.subList(0, Math.min(schedule.periods().size(), Math.max(bySchedule, byLessons)));
	}

}
