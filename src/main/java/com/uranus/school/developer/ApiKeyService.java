package com.uranus.school.developer;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.auth.RefreshToken;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.developer.ApiKey.Issued;
import com.uranus.school.developer.ApiKey.Status;
import com.uranus.school.open.ApiPermission;

import org.springframework.stereotype.Service;

/**
 * API 키의 발급과 승인. 개발자, 학교, 플랫폼 중 부르는 쪽이 정한 DatabaseScope 안에서 호출해야 한다.
 * 다른 개발자나 다른 학교의 키는 그 범위에서 보이지 않으므로 없는 키로 답한다.
 */
@Service
class ApiKeyService {

	static final int MAX_KEYS = 5;

	/** 코드 저장소에 실수로 올린 키를 찾을 수 있게 앞에 붙인다. */
	private static final String PREFIX = "uranus_";

	private static final int HINT_LENGTH = 4;

	private final ApiKeyRepository keys;

	private final DeveloperRepository developers;

	ApiKeyService(ApiKeyRepository keys, DeveloperRepository developers) {
		this.keys = keys;
		this.developers = developers;
	}

	// 개발자

	/** 학생 앱과 같은 조회는 바로 쓸 수 있고, permissions는 학교 관리자가 승인해야 쓸 수 있다. */
	Issued create(UUID developerId, UUID schoolId, String name, Set<ApiPermission> permissions, String purpose) {
		requireActive(developerId);
		if (keys.count() >= MAX_KEYS) {
			throw new ApiException(ErrorCode.API_KEY_LIMIT);
		}
		String secret = newSecret();
		UUID id = keys.insert(developerId, schoolId, name.strip(), RefreshToken.hash(secret), hint(secret));
		if (!permissions.isEmpty()) {
			insertRequest(id, permissions, purpose);
		}
		return new Issued(get(id), secret);
	}

	/** 예전 값은 바로 쓸 수 없게 되고, 승인받은 조회는 그대로 남는다. */
	Issued reissue(UUID developerId, UUID id) {
		requireActive(developerId);
		lock(id);
		String secret = newSecret();
		keys.updateSecret(id, RefreshToken.hash(secret), hint(secret));
		return new Issued(get(id), secret);
	}

	void delete(UUID id) {
		lock(id);
		keys.delete(id);
	}

	ApiKey request(UUID developerId, UUID id, Set<ApiPermission> permissions, String purpose) {
		requireActive(developerId);
		lock(id);
		insertRequest(id, permissions, purpose);
		return get(id);
	}

	ApiKey withdraw(UUID id) {
		lock(id);
		if (!keys.deletePendingRequest(id)) {
			throw new ApiException(ErrorCode.API_REQUEST_CLOSED);
		}
		return get(id);
	}

	private void insertRequest(UUID id, Set<ApiPermission> requested, String purpose) {
		ApiKey key = get(id);
		if (key.request() != null && key.request().status() == Status.PENDING) {
			throw new ApiException(ErrorCode.API_REQUEST_PENDING);
		}
		Set<ApiPermission> added = EnumSet.noneOf(ApiPermission.class);
		added.addAll(requested);
		added.removeAll(key.permissions());
		if (added.isEmpty()) {
			throw ApiException.invalid("새로 쓸 조회를 골라 주세요.");
		}
		if (added.contains(ApiPermission.CHANGE_REASONS) && !added.contains(ApiPermission.CHANGES)
				&& !key.permissions().contains(ApiPermission.CHANGES)) {
			throw ApiException.invalid("사유는 바뀐 수업 내역과 함께 신청해 주세요.");
		}
		if (purpose == null || purpose.isBlank()) {
			throw ApiException.invalid("어디에 쓸지 적어 주세요.");
		}
		keys.insertRequest(id, added, purpose.strip());
	}

	private void requireActive(UUID developerId) {
		Developer developer = developers.findForUpdate(developerId)
			.orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
		if (developer.block() != null) {
			throw new ApiException(ErrorCode.DEVELOPER_BLOCKED);
		}
	}

	private static String newSecret() {
		return PREFIX + RefreshToken.newSecret();
	}

	private static String hint(String secret) {
		return secret.substring(secret.length() - HINT_LENGTH);
	}

	// 학교 관리자

	ApiKey approve(UUID requestId, UUID accountId) {
		ApiKey key = decide(requestId, Status.APPROVED, accountId, null);
		keys.grant(key.id(), key.request().permissions());
		return get(key.id());
	}

	ApiKey reject(UUID requestId, UUID accountId, String reason) {
		return decide(requestId, Status.REJECTED, accountId, blankToNull(reason));
	}

	private ApiKey decide(UUID requestId, Status status, UUID accountId, String reason) {
		// 신청을 취소하면 지우므로 없는 신청은 취소된 것으로 답한다.
		UUID keyId = keys.keyOfRequest(requestId).orElseThrow(() -> new ApiException(ErrorCode.API_REQUEST_CLOSED));
		lock(keyId);
		if (!keys.decide(requestId, status, accountId, reason)) {
			throw new ApiException(ErrorCode.API_REQUEST_CLOSED);
		}
		return get(keyId);
	}

	ApiKey stopBySchool(UUID id, String reason) {
		lockRequested(id);
		keys.setSchoolStop(id, true, blankToNull(reason));
		return get(id);
	}

	ApiKey resumeBySchool(UUID id) {
		lockRequested(id);
		keys.setSchoolStop(id, false, null);
		return get(id);
	}

	/** 학교의 목록에 없는 키는 중지할 수도 없다. */
	private void lockRequested(UUID id) {
		lock(id);
		if (get(id).request() == null) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	// 운영자

	ApiKey stopByOperator(UUID id, String reason) {
		lock(id);
		keys.setOperatorStop(id, true, reason.strip());
		return get(id);
	}

	ApiKey resumeByOperator(UUID id) {
		lock(id);
		keys.setOperatorStop(id, false, null);
		return get(id);
	}

	private void lock(UUID id) {
		if (!keys.lock(id)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	private ApiKey get(UUID id) {
		return keys.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}

}
