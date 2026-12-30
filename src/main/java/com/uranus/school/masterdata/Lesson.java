package com.uranus.school.masterdata;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 같은 시간에 함께 움직이는 수업 단위. 학급 수업은 학급과 분반이 하나씩이고, 이동수업 묶음은 분반이 여러 개다.
 *
 * @param blocks 주당 시수를 나누는 방식. [2, 1]은 2시간 연속 한 번과 1시간 한 번이다.
 */
public record Lesson(UUID id, String name, List<UUID> classIds, List<Integer> blocks, List<Section> sections,
		List<FixedSlot> fixedSlots) {

	/** 교실이 null이면 학급 교실에서 수업한다. 이동수업에서는 아직 정하지 않았다는 뜻이다. */
	public record Section(UUID id, UUID subjectId, UUID roomId, List<UUID> teacherIds) {
	}

	/** block은 blocks에서의 순서(0부터)이며, 연속 수업이면 시작 교시를 적는다. */
	public record FixedSlot(@NotNull @Min(0) Integer block, @NotNull @Min(1) @Max(5) Integer day,
			@NotNull @Min(1) @Max(10) Integer period) {
	}

	record Input(@Size(max = 50) String name,
			@NotEmpty(message = "학급을 선택해 주세요.") @Size(max = 50) List<@NotNull UUID> classIds,
			@NotEmpty(message = "주당 시수를 입력해 주세요.") @Size(max = 20) List<@NotNull @Min(1) @Max(10) Integer> blocks,
			@NotEmpty(message = "과목을 선택해 주세요.") @Size(max = 30) List<@NotNull @Valid SectionInput> sections,
			@NotNull @Size(max = 20) List<@NotNull @Valid FixedSlot> fixedSlots) {
	}

	record SectionInput(@NotNull(message = "과목을 선택해 주세요.") UUID subjectId, UUID roomId,
			@NotEmpty(message = "교사를 선택해 주세요.") @Size(max = 10) List<@NotNull UUID> teacherIds) {
	}

}
