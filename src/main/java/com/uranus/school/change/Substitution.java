package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.common.Person;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 정한 날짜의 수업을 다른 교사가 대신한다.
 *
 * @param date 실제로 수업하는 날. 교체로 옮긴 수업이면 옮긴 날이다.
 * @param blockId 주간 시간표에 있는 수업의 id
 * @param teacher 원래 담당 교사
 * @param reason 관련 교사와 관리자에게만 보여준다. 적지 않았으면 null이다.
 */
public record Substitution(UUID id, UUID blockId, LocalDate date, int period, int length, List<String> classes,
		String lesson, Person teacher, Person substitute, String reason) {

	/** date는 주간 시간표대로라면 수업하는 날이다. 교체로 옮긴 수업도 원래 날짜로 찾는다. */
	record Input(@NotNull(message = "수업을 선택해 주세요.") UUID blockId, @NotNull(message = "날짜를 선택해 주세요.") LocalDate date,
			@NotNull(message = "수업할 수 없는 교사를 선택해 주세요.") UUID teacherId,
			@NotNull(message = "대강할 교사를 선택해 주세요.") UUID substituteId,
			@Size(max = 200, message = "사유는 200자까지 쓸 수 있습니다.") String reason) {
	}

	record Change(@NotNull(message = "대강할 교사를 선택해 주세요.") UUID substituteId,
			@Size(max = 200, message = "사유는 200자까지 쓸 수 있습니다.") String reason) {
	}

}
