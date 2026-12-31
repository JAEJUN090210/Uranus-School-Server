package com.uranus.school.developer;

import com.uranus.school.auth.RefreshToken;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.developer.ApiKeyRepository.Credential;
import com.uranus.school.open.OpenCaller;
import com.uranus.school.school.School;
import com.uranus.school.viewing.StudentAccess;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/** 요청마다 키와 학교 코드를 확인하고 호출 수를 센다. 그래서 중지, 제한, 학교 코드 재발급이 바로 적용된다. */
@Component
class ApiKeyAccess {

	private static final String BEARER = "Bearer ";

	private final DatabaseScope scope;

	private final ApiKeyRepository keys;

	private final ApiKeyUsageRepository usage;

	private final StudentAccess schools;

	ApiKeyAccess(DatabaseScope scope, ApiKeyRepository keys, ApiKeyUsageRepository usage, StudentAccess schools) {
		this.scope = scope;
		this.keys = keys;
		this.usage = usage;
		this.schools = schools;
	}

	OpenCaller check(HttpServletRequest request) {
		Credential key = scope.platform(() -> keys.findBySecret(RefreshToken.hash(secret(request))))
			.orElseThrow(() -> new ApiException(ErrorCode.INVALID_API_KEY));
		if (key.blocked()) {
			throw new ApiException(ErrorCode.DEVELOPER_BLOCKED);
		}
		if (key.stopped()) {
			throw new ApiException(ErrorCode.API_KEY_STOPPED);
		}
		String code = request.getHeader(StudentAccess.SCHOOL_CODE);
		if (code == null || code.isBlank()) {
			throw ApiException.invalid(StudentAccess.SCHOOL_CODE + " 헤더에 학교 코드를 넣어 주세요.");
		}
		School school = schools.find(code, request);
		if (!school.id().equals(key.schoolId())) {
			throw new ApiException(ErrorCode.API_KEY_SCHOOL_MISMATCH);
		}
		if (!scope.platform(() -> usage.count(key.id()))) {
			throw new ApiException(scope.platform(() -> usage.isDayFull(key.id())) ? ErrorCode.API_DAILY_LIMIT
					: ErrorCode.API_MINUTE_LIMIT);
		}
		return new OpenCaller(key.id(), key.schoolId(), key.permissions());
	}

	private static String secret(HttpServletRequest request) {
		String header = request.getHeader("Authorization");
		if (header == null || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			throw new ApiException(ErrorCode.INVALID_API_KEY);
		}
		return header.substring(BEARER.length()).strip();
	}

}
