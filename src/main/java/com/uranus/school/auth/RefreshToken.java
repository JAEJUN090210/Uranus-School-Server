package com.uranus.school.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** "세션ID.비밀값" 형식의 갱신 토큰. 서버에는 비밀값의 해시만 저장한다. */
public record RefreshToken(UUID sessionId, String secret) {

	private static final SecureRandom RANDOM = new SecureRandom();

	public static String newSecret() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public static Optional<RefreshToken> parse(String value) {
		int dot = value.indexOf('.');
		if (dot < 0) {
			return Optional.empty();
		}
		try {
			return Optional.of(new RefreshToken(UUID.fromString(value.substring(0, dot)), value.substring(dot + 1)));
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
	}

	public static String hash(String secret) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public String value() {
		return sessionId + "." + secret;
	}

}
