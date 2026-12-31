package com.uranus.school.change;

import java.time.LocalDate;
import java.util.UUID;

import com.uranus.school.common.Person;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 정한 날짜의 빈 시간에 수업을 한 번 더 한다.
 *
 * @param schoolClass "1-2"
 * @param room 교실을 정하지 않았으면 null이다.
 * @param reason 그 교사와 관리자에게만 보여준다. 적지 않았으면 null이다.
 */
public record Makeup(UUID id, LocalDate date, int period, int length, String schoolClass, String lesson, Person teacher,
		String room, String reason) {

	/** length를 정하지 않으면 한 교시이다. */
	record Input(@NotNull(message = "날짜를 선택해 주세요.") LocalDate date,
			@NotNull(message = "교시를 선택해 주세요.") @Min(1) Integer period, @Min(1) @Max(10) Integer length,
			@NotNull(message = "학급을 선택해 주세요.") Integer grade, @NotNull(message = "학급을 선택해 주세요.") Integer number,
			@NotNull(message = "과목을 선택해 주세요.") UUID subjectId, @NotNull(message = "교사를 선택해 주세요.") UUID teacherId,
			UUID roomId, @Size(max = 200, message = "사유는 200자까지 쓸 수 있습니다.") String reason) {

		int lastPeriod() {
			return period + (length == null ? 1 : length) - 1;
		}

	}

}
