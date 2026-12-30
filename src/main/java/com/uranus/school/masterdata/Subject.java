package com.uranus.school.masterdata;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record Subject(UUID id, String name, String shortName) {

	record Input(@NotBlank(message = "과목 이름을 입력해 주세요.") @Size(max = 50) String name,
			@NotBlank(message = "약칭을 입력해 주세요.") @Size(max = 10) String shortName) {
	}

}
