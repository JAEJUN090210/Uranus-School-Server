package com.uranus.school.masterdata;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record Term(UUID id, int schoolYear, int semester, LocalDate startsOn, LocalDate endsOn) {

	/** copyFromTermId를 지정하면 그 학기의 일과, 학급, 교사 조건, 수업을 복사한다. 새로 만들 때만 쓴다. */
	record Input(@NotNull @Min(2000) @Max(2100) Integer schoolYear, @NotNull @Min(1) @Max(2) Integer semester,
			@NotNull LocalDate startsOn, @NotNull LocalDate endsOn, UUID copyFromTermId) {
	}

}
