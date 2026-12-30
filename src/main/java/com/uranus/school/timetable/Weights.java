package com.uranus.school.timetable;

import jakarta.validation.constraints.NotNull;

/**
 * @param subjectSpread 같은 과목이 하루에 몰리지 않게 한다.
 * @param teacherBalance 교사의 수업을 요일별로 고르게 나눈다.
 * @param periodVariety 같은 과목이 항상 같은 교시에 놓이지 않게 한다.
 */
public record Weights(@NotNull Importance subjectSpread, @NotNull Importance teacherBalance,
		@NotNull Importance periodVariety) {

	public static final Weights DEFAULT = new Weights(Importance.HIGH, Importance.MEDIUM, Importance.LOW);

}
