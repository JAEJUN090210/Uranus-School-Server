package com.uranus.school.account;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AccountRequests {

	public static final String LOGIN_ID_PATTERN = "[A-Za-z0-9._-]{4,30}";

	private AccountRequests() {
	}

	public record Create(
			@NotNull(message = "아이디를 입력해 주세요.") @Pattern(regexp = LOGIN_ID_PATTERN,
					message = "아이디는 영문, 숫자, 점, 밑줄, 하이픈으로 4~30자여야 합니다.") String loginId,
			@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50, message = "이름은 50자 이하여야 합니다.") String name) {
	}

	public record CreateForTeacher(@NotNull(message = "교사를 선택해 주세요.") UUID teacherId,
			@NotNull(message = "아이디를 입력해 주세요.") @Pattern(regexp = LOGIN_ID_PATTERN,
					message = "아이디는 영문, 숫자, 점, 밑줄, 하이픈으로 4~30자여야 합니다.") String loginId) {
	}

	public record SetActive(@NotNull(message = "사용 여부를 선택해 주세요.") Boolean active) {
	}

}
