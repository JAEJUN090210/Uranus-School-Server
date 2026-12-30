package com.uranus.school.masterdata;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 한 학기 동안의 교사별 편성 조건. 제한이 null이면 학교 기본값을 쓴다. */
public record TeacherCondition(UUID teacherId, Integer maxDailyLessons, Integer maxConsecutiveLessons,
		List<Slot> unavailable) {

	record Input(@Min(1) @Max(10) Integer maxDailyLessons, @Min(1) @Max(10) Integer maxConsecutiveLessons,
			@NotNull @Size(max = 50) List<@NotNull @Valid Slot> unavailable) {
	}

}
