package com.uranus.school.notice;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 공지사항. 제목과 글만 쓸 수 있다.
 *
 * @param author 작성자 이름. 학생에게는 학교 설정에 따라 가리거나 null로 보낸다.
 * @param mine 로그인한 사람이 쓴 공지인지. 학생에게는 늘 false이다.
 * @param targets 학교 전체 공지면 비어 있다.
 * @param editedAt 고친 적이 없으면 null이다.
 */
public record Notice(UUID id, String title, String body, String author, boolean mine, boolean wholeSchool,
		List<Target> targets, boolean pinned, OffsetDateTime createdAt, OffsetDateTime editedAt) {

	/** number가 null이면 그 학년 전체이다. */
	public record Target(@NotNull @Min(1) @Max(6) Integer grade, @Min(1) Integer number) {
	}

	Notice withAuthor(String name) {
		return new Notice(id, title, body, name, mine, wholeSchool, targets, pinned, createdAt, editedAt);
	}

	record Input(@NotBlank(message = "제목을 입력해 주세요.") @Size(max = 100, message = "제목은 100자까지 쓸 수 있습니다.") String title,
			@NotBlank(message = "내용을 입력해 주세요.") @Size(max = 2000, message = "내용은 2,000자까지 쓸 수 있습니다.") String body,
			@NotNull Boolean wholeSchool, @NotNull @Size(max = 200) List<@NotNull @Valid Target> targets) {
	}

	record Pin(@NotNull Boolean pinned) {
	}

}
