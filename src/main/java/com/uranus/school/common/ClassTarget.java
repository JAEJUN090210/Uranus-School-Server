package com.uranus.school.common;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 학년이나 반. number가 null이면 그 학년 전체이다. */
public record ClassTarget(@NotNull @Min(1) @Max(6) Integer grade, @Min(1) Integer number) {

	/** 반은 "1-2", 학년 전체는 "1" */
	public String label() {
		return grade + (number == null ? "" : "-" + number);
	}

}
