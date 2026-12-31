package com.uranus.school.developer;

import java.util.Optional;
import java.util.UUID;

import com.uranus.school.auth.AccessTokens;
import com.uranus.school.auth.AuthProperties;
import com.uranus.school.auth.RefreshToken;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;

import org.springframework.stereotype.Service;

/** 개발자의 GitHub 로그인. 제한된 개발자도 이유를 볼 수 있게 로그인은 막지 않는다. */
@Service
class DeveloperAuthService {

	private final DatabaseScope scope;

	private final DeveloperRepository developers;

	private final GithubClient github;

	private final AccessTokens accessTokens;

	private final AuthProperties properties;

	DeveloperAuthService(DatabaseScope scope, DeveloperRepository developers, GithubClient github,
			AccessTokens accessTokens, AuthProperties properties) {
		this.scope = scope;
		this.developers = developers;
		this.github = github;
		this.accessTokens = accessTokens;
		this.properties = properties;
	}

	record Tokens(String accessToken, long expiresIn, String refreshToken) {
	}

	String githubClientId() {
		return github.clientId();
	}

	Tokens login(String code, String redirectUri, String codeVerifier) {
		// GitHub의 응답을 기다리는 동안 DB 연결을 잡아 두지 않는다.
		GithubClient.User user = github.user(code, redirectUri, codeVerifier);
		String secret = RefreshToken.newSecret();
		return scope.platform(() -> {
			UUID developerId = developers.save(user);
			UUID sessionId = developers.createSession(developerId, RefreshToken.hash(secret),
					properties.refreshTokenTtl());
			return tokens(developerId, new RefreshToken(sessionId, secret));
		});
	}

	/** 갱신 토큰은 한 번만 쓸 수 있다. 이미 쓴 토큰이 다시 오면 유출로 보고 세션을 끊는다. */
	Tokens refresh(String refreshToken) {
		RefreshToken token = RefreshToken.parse(refreshToken)
			.orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED));
		String secret = RefreshToken.newSecret();
		Optional<UUID> developer = scope.platform(() -> {
			Optional<UUID> found = developers.rotateSession(token.sessionId(), RefreshToken.hash(token.secret()),
					RefreshToken.hash(secret), properties.refreshTokenTtl());
			if (found.isEmpty()) {
				developers.deleteSession(token.sessionId());
			}
			return found;
		});
		// 세션 삭제가 저장되도록 오류는 트랜잭션 밖에서 던진다.
		return developer.map(id -> tokens(id, new RefreshToken(token.sessionId(), secret)))
			.orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED));
	}

	/** 이미 끝난 세션이어도 성공으로 처리한다. */
	void logout(String refreshToken) {
		RefreshToken.parse(refreshToken).ifPresent(token -> scope.platform(() -> {
			developers.deleteSession(token.sessionId(), RefreshToken.hash(token.secret()));
			return null;
		}));
	}

	Developer me(UUID developerId) {
		return scope.developer(developerId, () -> developers.find(developerId))
			.orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
	}

	private Tokens tokens(UUID developerId, RefreshToken refreshToken) {
		return new Tokens(accessTokens.issueForDeveloper(developerId), accessTokens.ttlSeconds(), refreshToken.value());
	}

}
