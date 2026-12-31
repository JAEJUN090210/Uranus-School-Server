package com.uranus.school.developer;

import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.open.ApiPermission;

/**
 * API 키. 키의 값은 저장하지 않으므로 발급할 때만 보여줄 수 있다.
 *
 * @param hint 키를 알아볼 수 있는 끝 네 글자
 * @param permissions 학교 관리자가 승인한 조회
 * @param request 가장 최근의 신청. 신청한 적이 없으면 null
 * @param calls 호출 수. 제한을 넘어 막은 것은 세지 않는다.
 * @param schoolStop 학교 관리자가 중지하지 않았으면 null
 * @param operatorStop 운영자가 중지하지 않았으면 null
 */
record ApiKey(UUID id, String name, String hint, Owner developer, SchoolName school, Set<ApiPermission> permissions,
		Request request, Calls calls, Stop schoolStop, Stop operatorStop, OffsetDateTime createdAt) {

	enum Status {

		PENDING, APPROVED, REJECTED

	}

	record Owner(UUID id, String githubLogin, String name) {
	}

	record SchoolName(UUID id, String name) {
	}

	/** @param reason 거절한 이유. 적지 않았으면 null */
	record Request(UUID id, Set<ApiPermission> permissions, String purpose, Status status, String reason,
			OffsetDateTime createdAt, OffsetDateTime decidedAt) {
	}

	/** @param recent 오늘까지 30일 */
	record Calls(int today, int recent) {
	}

	/** @param secret 다시 볼 수 없는 키의 값 */
	record Issued(ApiKey key, String secret) {
	}

}
