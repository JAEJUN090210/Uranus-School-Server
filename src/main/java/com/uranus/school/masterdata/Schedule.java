package com.uranus.school.masterdata;

import java.time.LocalTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 일과: 1교시부터 차례로 적은 시각과 학년별 월~금 교시 수. */
public record Schedule(@NotNull @Size(min = 1, max = 10) List<@NotNull @Valid Period> periods,
		@NotNull @Size(max = 6) List<@NotNull @Valid GradeDays> grades) {

	public record Period(@NotNull LocalTime startsAt, @NotNull LocalTime endsAt) {
	}

	public record GradeDays(@NotNull @Min(1) @Max(6) Integer grade,
			@NotNull @Size(min = 5, max = 5) List<@NotNull @Min(0) @Max(10) Integer> periodsByDay) {
	}

}
