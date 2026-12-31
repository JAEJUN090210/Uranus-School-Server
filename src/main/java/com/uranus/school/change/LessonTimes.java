package com.uranus.school.change;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.uranus.school.common.ApiException;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 수업을 할 수 있는 날짜와 교시. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class LessonTimes {

	private final JdbcClient jdbc;

	LessonTimes(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 학기 중의 평일이고, 정한 교시가 있으며 첫 교시가 아직 시작하지 않았는지 확인한다.
	 *
	 * @return 그 날의 학기
	 */
	UUID requireUpcoming(LocalDate date, int firstPeriod, int lastPeriod) {
		if (date.getDayOfWeek().getValue() > DayOfWeek.FRIDAY.getValue()) {
			throw ApiException.invalid("월요일부터 금요일까지의 날짜를 골라 주세요.");
		}
		UUID term = jdbc.sql("select id from term where :date between starts_on and ends_on")
			.param("date", date)
			.query(UUID.class)
			.optional()
			.orElseThrow(() -> ApiException.invalid("학기 중의 날짜를 골라 주세요."));
		List<LocalTime> startsAt = startsAt(date);
		if (firstPeriod > lastPeriod || lastPeriod > startsAt.size()) {
			throw ApiException.invalid("교시를 확인해 주세요.");
		}
		ChangeClock.requireUpcoming(date.atTime(startsAt.get(firstPeriod - 1)));
		return term;
	}

	LocalDateTime startOf(LocalDate date, int period) {
		return date.atTime(startsAt(date).get(period - 1));
	}

	/** 이미 정해 둔 일을 되돌릴 때 그 교시가 시작하지 않았는지만 확인한다. 그사이 교시가 줄었으면 날짜만 본다. */
	void requireNotStarted(LocalDate date, int firstPeriod) {
		List<LocalTime> startsAt = startsAt(date);
		ChangeClock.requireUpcoming(
				date.atTime(firstPeriod <= startsAt.size() ? startsAt.get(firstPeriod - 1) : LocalTime.MIN));
	}

	/** 그 날 적용되는 시간표를 공개했는지. */
	boolean isPublished(LocalDate date) {
		return jdbc.sql("select applied_timetable(:date) is not null").param("date", date).query(Boolean.class).single();
	}

	private List<LocalTime> startsAt(LocalDate date) {
		return jdbc.sql("""
				select p.starts_at from term_period p join term on term.id = p.term_id
				where :date between term.starts_on and term.ends_on order by p.period
				""").param("date", date).query(LocalTime.class).list();
	}

}
