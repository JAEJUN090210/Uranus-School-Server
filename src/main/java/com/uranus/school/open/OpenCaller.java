package com.uranus.school.open;

import java.util.Set;
import java.util.UUID;

/**
 * API 키로 조회하는 프로그램.
 *
 * @param permissions 학교 관리자가 승인한 조회
 */
public record OpenCaller(UUID keyId, UUID schoolId, Set<ApiPermission> permissions) {

	public boolean has(ApiPermission permission) {
		return permissions.contains(permission);
	}

}
