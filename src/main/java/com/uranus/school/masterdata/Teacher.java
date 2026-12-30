package com.uranus.school.masterdata;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 시간표에 넣을 교사. 로그인 계정이 없으면 accountId가 null이다.
 *
 * @param label 동명이인을 구별하는 표시. 필요 없으면 null이다.
 */
public record Teacher(UUID id, String name, String label, boolean active, UUID accountId, List<UUID> subjectIds) {

	record Input(@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50) String name,
			@Size(max = 20) String label, @NotNull Boolean active,
			@NotNull @Size(max = 20) List<@NotNull UUID> subjectIds) {
	}

	/** 화면과 엑셀에서 교사를 가리키는 이름. 예: 김민수(수학) */
	public String displayName() {
		return displayName(name, label);
	}

	static String displayName(String name, String label) {
		return label == null ? name : name + "(" + label + ")";
	}

	/** 수업을 맡은 학교 관리자처럼 이미 있는 계정을 연결한다. null이면 연결을 끊는다. */
	record AccountLink(UUID accountId) {
	}

}
