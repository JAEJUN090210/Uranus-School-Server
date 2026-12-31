package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.common.ClassTarget;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 정한 날짜와 교시의 수업을 하지 않는다.
 *
 * @param firstPeriod 하루 전체면 lastPeriod와 함께 null이다.
 * @param targets 학교 전체면 비어 있다.
 * @param reason 교사와 관리자에게만 보여준다.
 */
public record Closure(UUID id, LocalDate date, Integer firstPeriod, Integer lastPeriod, boolean wholeSchool,
		List<ClassTarget> targets, String reason) {

	/** cancelChanges는 그 시간의 대강과 교체가 취소되는 것을 확인했다는 뜻이다. */
	record Input(@NotNull(message = "날짜를 선택해 주세요.") LocalDate date, @Min(1) Integer firstPeriod,
			@Min(1) Integer lastPeriod, @NotNull Boolean wholeSchool,
			@NotNull @Size(max = 200) List<@NotNull @Valid ClassTarget> targets,
			@NotBlank(message = "이유를 입력해 주세요.") @Size(max = 200, message = "이유는 200자까지 쓸 수 있습니다.") String reason,
			boolean cancelChanges) {
	}

}
