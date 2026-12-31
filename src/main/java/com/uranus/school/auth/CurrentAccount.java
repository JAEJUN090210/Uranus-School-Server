package com.uranus.school.auth;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

import com.uranus.school.account.Role;

/** 액세스 토큰에 담긴 로그인 정보. 운영자는 schoolId가 없다. */
public record CurrentAccount(UUID id, UUID schoolId, Role role, UUID sessionId) {

	static final String SCHOOL_ID = "school_id";

	static final String ROLE = "role";

	static final String SESSION_ID = "session_id";

	static final String MUST_CHANGE_PASSWORD = "must_change_password";

	public static CurrentAccount from(Jwt jwt) {
		return new CurrentAccount(UUID.fromString(jwt.getSubject()), uuid(jwt, SCHOOL_ID),
				Role.valueOf(jwt.getClaimAsString(ROLE)), uuid(jwt, SESSION_ID));
	}

	private static UUID uuid(Jwt jwt, String claim) {
		String value = jwt.getClaimAsString(claim);
		return value == null ? null : UUID.fromString(value);
	}

}
