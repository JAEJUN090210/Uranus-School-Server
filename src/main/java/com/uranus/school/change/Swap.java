package com.uranus.school.change;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.uranus.school.common.Person;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 두 교사가 수업 자리를 바꾸는 요청. 관리자와 두 교사만 볼 수 있다.
 *
 * @param note 거절, 반려, 취소한 이유. 없으면 null이다.
 * @param expiresAt 이때까지 승인이 끝나지 않으면 만료된다. 두 수업 중 먼저 하는 수업의 시작 시각이다.
 */
public record Swap(UUID id, Status status, Side requester, Side peer, String reason, String note,
		OffsetDateTime createdAt, OffsetDateTime expiresAt) {

	public enum Status {

		/** 상대 교사의 응답을 기다린다. */
		PEER_PENDING,
		/** 상대가 수락했고 관리자의 승인을 기다린다. */
		ADMIN_PENDING,
		/** 시간표에 반영했다. */
		APPLIED,
		/** 상대 교사가 거절했다. */
		REJECTED,
		/** 관리자가 반려했다. */
		RETURNED,
		/** 요청한 교사나 관리자가 취소했거나, 그사이 시간표가 바뀌어 반영하지 못했다. */
		CANCELLED,
		/** 승인이 끝나기 전에 수업이 시작했다. 저장하지 않고 조회할 때 판단한다. */
		EXPIRED

	}

	/** 바꾸기 전의 수업. date와 period는 원래 자리다. */
	public record Side(Person teacher, UUID blockId, LocalDate date, int period, int length, List<String> classes,
			String lesson) {
	}

	/**
	 * 바꿀 수 있는 상대 수업.
	 *
	 * @param problem 바꿀 수 없으면 그 이유, 바꿀 수 있으면 null
	 */
	public record Option(UUID blockId, LocalDate date, int period, int length, String lesson, Person teacher,
			String problem, String message) {
	}

	record Input(@NotNull(message = "바꿀 수업을 선택해 주세요.") UUID blockId, @NotNull(message = "날짜를 선택해 주세요.") LocalDate date,
			@NotNull(message = "상대 수업을 선택해 주세요.") UUID peerBlockId,
			@NotNull(message = "상대 수업의 날짜를 선택해 주세요.") LocalDate peerDate,
			@NotBlank(message = "사유를 입력해 주세요.") @Size(max = 200, message = "사유는 200자까지 쓸 수 있습니다.") String reason) {
	}

	record Note(@Size(max = 200, message = "이유는 200자까지 쓸 수 있습니다.") String note) {
	}

}
