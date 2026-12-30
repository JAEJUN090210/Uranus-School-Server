package com.uranus.school.masterdata;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record Room(UUID id, String name, String type) {

	record Input(@NotBlank(message = "교실 이름을 입력해 주세요.") @Size(max = 50) String name,
			@NotBlank(message = "교실 유형을 입력해 주세요.") @Size(max = 30) String type) {
	}

}
