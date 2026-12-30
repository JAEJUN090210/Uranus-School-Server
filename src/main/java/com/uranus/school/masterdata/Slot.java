package com.uranus.school.masterdata;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 요일(1=월 ~ 5=금)과 교시. */
public record Slot(@NotNull @Min(1) @Max(5) Integer day, @NotNull @Min(1) @Max(10) Integer period) {
}
