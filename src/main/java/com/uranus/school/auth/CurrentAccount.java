package com.uranus.school.auth;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;

import com.uranus.school.account.Role;

/** 액세스 토큰에 담긴 로그인 정보. 운영자는 schoolId가 없다. */
public record CurrentAccount(UUID id, UUID schoolId, Role role) {

	static final String SCHOOL_ID = "school_id";

	static final String ROLE = "role";

	static final String MUST_CHANGE_PASSWORD = "must_change_password";

	public static CurrentAccount from(Jwt jwt) {
		String schoolId = jwt.getClaimAsString(SCHOOL_ID);
		return new CurrentAccount(UUID.fromString(jwt.getSubject()), schoolId == null ? null : UUID.fromString(schoolId),
				Role.valueOf(jwt.getClaimAsString(ROLE)));
	}

}
