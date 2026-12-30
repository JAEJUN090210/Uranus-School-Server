package com.uranus.school.school;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 수업 수 제한은 교사별로 따로 정하지 않았을 때 쓰는 기본값이다. */
public record SchoolSettings(@NotNull TeacherNameVisibility teacherNameVisibility, @NotNull SwapApproval swapApproval,
		@NotNull @Min(1) @Max(10) Integer maxDailyLessons, @NotNull @Min(1) @Max(10) Integer maxConsecutiveLessons) {

	/** 학생 화면의 교사 이름 표시: 전체, 일부 가림, 숨김. */
	public enum TeacherNameVisibility {

		FULL, MASKED, HIDDEN

	}

	/** 수업 교체 승인: 상대 교사와 관리자, 상대 교사만. */
	public enum SwapApproval {

		PEER_AND_ADMIN, PEER_ONLY

	}

}
