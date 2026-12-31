package com.uranus.school.change;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

/** 학교 시간표는 한국 시각을 쓴다. */
final class ChangeClock {

	private static final Clock CLOCK = Clock.system(ZoneId.of("Asia/Seoul"));

	private ChangeClock() {
	}

	static LocalDate today() {
		return LocalDate.now(CLOCK);
	}

	static boolean isUpcoming(Placed lesson) {
		return isUpcoming(lesson.startsAt());
	}

	private static boolean isUpcoming(LocalDateTime startsAt) {
		return startsAt.isAfter(LocalDateTime.now(CLOCK));
	}

	static void requireUpcoming(Placed lesson) {
		requireUpcoming(lesson.startsAt());
	}

	static void requireUpcoming(LocalDateTime startsAt) {
		if (!isUpcoming(startsAt)) {
			throw new ApiException(ErrorCode.LESSON_STARTED);
		}
	}

	static OffsetDateTime startOf(Placed lesson) {
		return lesson.startsAt().atZone(CLOCK.getZone()).toOffsetDateTime();
	}

}
