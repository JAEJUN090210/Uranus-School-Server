package com.uranus.school.change;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.uranus.school.change.Swap.Status;
import com.uranus.school.common.Person;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 교사가 낸 대강이나 보강의 신청. 관리자와 관련 교사만 볼 수 있다.
 *
 * @param status 대강은 대신할 교사가 수락한 뒤 관리자가 승인하고, 보강은 관리자가 바로 승인한다. 승인한 것이 나중에 취소되면
 * CANCELLED가 된다.
 * @param requester 대강이면 빠지는 교사, 보강이면 수업할 교사
 * @param substitute 대신할 교사. 보강이면 null이다.
 * @param room 보강할 교실. 정하지 않았거나 대강이면 null이다.
 * @param note 거절, 반려, 취소한 이유. 없으면 null이다.
 * @param expiresAt 이때까지 승인이 끝나지 않으면 만료된다. 수업의 시작 시각이다.
 */
public record ChangeRequest(UUID id, Kind kind, Status status, Person requester, Person substitute, LocalDate date,
		int period, int length, List<String> classes, String lesson, String room, String reason, String note,
		OffsetDateTime createdAt, OffsetDateTime expiresAt) {

	public enum Kind {

		SUBSTITUTION, MAKEUP

	}

	/** date는 주간 시간표대로라면 수업하는 날이다. */
	record SubstitutionInput(@NotNull(message = "수업을 선택해 주세요.") UUID blockId,
			@NotNull(message = "날짜를 선택해 주세요.") LocalDate date,
			@NotNull(message = "대신할 교사를 선택해 주세요.") UUID substituteId,
			@NotBlank(message = "사유를 입력해 주세요.") @Size(max = 200, message = "사유는 200자까지 쓸 수 있습니다.") String reason) {
	}

	/** 자신이 할 보강만 신청한다. */
	record MakeupInput(@NotNull(message = "날짜를 선택해 주세요.") LocalDate date,
			@NotNull(message = "교시를 선택해 주세요.") @Min(1) Integer period, @Min(1) @Max(10) Integer length,
			@NotNull(message = "학급을 선택해 주세요.") Integer grade, @NotNull(message = "학급을 선택해 주세요.") Integer number,
			@NotNull(message = "과목을 선택해 주세요.") UUID subjectId, UUID roomId,
			@NotBlank(message = "사유를 입력해 주세요.") @Size(max = 200, message = "사유는 200자까지 쓸 수 있습니다.") String reason) {

		Makeup.Input by(UUID teacherId) {
			return new Makeup.Input(date, period, length, grade, number, subjectId, teacherId, roomId, reason);
		}

	}

}
