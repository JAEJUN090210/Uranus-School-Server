package com.uranus.school.change;

import java.time.LocalDate;

import com.uranus.school.common.ApiException;

/** 목록을 볼 기간. 정하지 않으면 오늘부터 정해진 주만큼 본다. */
record DateRange(LocalDate from, LocalDate to) {

	static DateRange of(LocalDate from, LocalDate to, int weeks) {
		LocalDate start = from != null ? from : ChangeClock.today();
		LocalDate end = to != null ? to : start.plusWeeks(weeks);
		if (end.isBefore(start) || end.isAfter(start.plusYears(1))) {
			throw ApiException.invalid("기간을 확인해 주세요. 한 번에 1년까지 볼 수 있습니다.");
		}
		return new DateRange(start, end);
	}

}
