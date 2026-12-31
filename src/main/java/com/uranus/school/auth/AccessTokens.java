package com.uranus.school.auth;

import java.time.Instant;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/** 짧게 쓰는 액세스 토큰을 만든다. */
@Component
public class AccessTokens {

	/** 개발자는 학교나 운영자의 계정이 아니므로 Role에 넣지 않는다. */
	public static final String DEVELOPER = "DEVELOPER";

	private final JwtEncoder jwtEncoder;

	private final AuthProperties properties;

	AccessTokens(JwtEncoder jwtEncoder, AuthProperties properties) {
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
	}

	public String issueForDeveloper(UUID developerId) {
		return issue(developerId, DEVELOPER, null, null, false);
	}

	String issue(UUID subject, String role, UUID schoolIdOrNull, UUID sessionIdOrNull, boolean mustChangePassword) {
		Instant now = Instant.now();
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
			.subject(subject.toString())
			.issuedAt(now)
			.expiresAt(now.plus(properties.accessTokenTtl()))
			.claim(CurrentAccount.ROLE, role)
			.claim(CurrentAccount.MUST_CHANGE_PASSWORD, mustChangePassword);
		if (schoolIdOrNull != null) {
			claims.claim(CurrentAccount.SCHOOL_ID, schoolIdOrNull.toString());
		}
		if (sessionIdOrNull != null) {
			claims.claim(CurrentAccount.SESSION_ID, sessionIdOrNull.toString());
		}
		return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
			.getTokenValue();
	}

	public long ttlSeconds() {
		return properties.accessTokenTtl().toSeconds();
	}

}
