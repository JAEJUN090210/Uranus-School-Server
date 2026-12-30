package com.uranus.school.timetable;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 시간표 초안 또는 공개된 시간표.
 *
 * @param hardPenalty 자동 편성이 지키지 못한 필수 조건의 정도. 아직 계산 전이면 null이다.
 * @param effectiveFrom 공개한 시간표의 적용 시작일. 초안이면 null이다.
 */
public record Timetable(UUID id, UUID termId, String name, Status status, int minutes, Importance subjectSpread,
		Importance teacherBalance, Importance periodVariety, Long hardPenalty, Long softPenalty,
		OffsetDateTime createdAt, OffsetDateTime startedAt, OffsetDateTime finishedAt, LocalDate effectiveFrom) {

	public enum Status {

		QUEUED, RUNNING, DONE, FAILED, CANCELLED

	}

	boolean isGenerating() {
		return status == Status.QUEUED || status == Status.RUNNING;
	}

	Weights weights() {
		return new Weights(subjectSpread, teacherBalance, periodVariety);
	}

	/** 시간표에 놓인 수업. 이동수업은 sections가 여러 개다. */
	public record Lesson(UUID sourceLessonId, String name, List<UUID> classIds, List<Section> sections,
			List<Block> blocks) {
	}

	public record Section(UUID subjectId, UUID roomId, List<UUID> teacherIds) {
	}

	/**
	 * @param pinned 다시 편성할 때 그대로 둔다.
	 * @param fixed 기초 자료에서 시간을 고정한 수업이다.
	 */
	public record Block(UUID id, int length, Integer day, Integer period, boolean pinned, boolean fixed) {
	}

	/** 공개할 수 없는 문제(violations)와 살펴볼 문제(warnings)를 함께 담은 시간표 전체. */
	public record Detail(Timetable timetable, List<Lesson> lessons, List<Issue> violations, List<Issue> warnings) {
	}

}
