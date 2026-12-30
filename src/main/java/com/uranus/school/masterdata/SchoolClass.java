package com.uranus.school.masterdata;

import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record SchoolClass(UUID id, int grade, int number, UUID homeRoomId) {

	record Input(@NotNull @Min(1) @Max(6) Integer grade, @NotNull @Min(1) @Max(50) Integer number, UUID homeRoomId) {
	}

}
