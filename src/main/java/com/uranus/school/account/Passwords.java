package com.uranus.school.account;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

@Component
public class Passwords {

	private static final int BCRYPT_MAX_BYTES = 72;

	private static final int TEMPORARY_LENGTH = 12;

	private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz";

	private static final String DIGITS = "23456789";

	private static final String SYMBOLS = "!@#$%*?";

	private final SecureRandom random = new SecureRandom();

	private final PasswordEncoder encoder;

	private final String dummyHash;

	Passwords(PasswordEncoder encoder) {
		this.encoder = encoder;
		this.dummyHash = encoder.encode("dummy-password");
	}

	/** 새 비밀번호가 조건에 맞는지 확인하고 해시를 만든다. */
	public String hashNew(String password) {
		boolean letter = password.chars().anyMatch(c -> c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z');
		boolean digit = password.chars().anyMatch(c -> c >= '0' && c <= '9');
		boolean symbol = password.chars().anyMatch(c -> !Character.isLetterOrDigit(c) && !Character.isWhitespace(c));
		if (password.length() < 8 || !letter || !digit || !symbol) {
			throw new ApiException(ErrorCode.PASSWORD_POLICY);
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
			throw new ApiException(ErrorCode.PASSWORD_TOO_LONG);
		}
		return encoder.encode(password);
	}

	public boolean matches(String password, String hash) {
		return encoder.matches(password, hash);
	}

	/** 계정이 없을 때도 비슷한 시간을 써서 응답 시간으로 계정 유무를 알 수 없게 한다. */
	public void simulateCheck(String password) {
		encoder.matches(password, dummyHash);
	}

	public String temporary() {
		String all = LETTERS + DIGITS + SYMBOLS;
		while (true) {
			StringBuilder password = new StringBuilder(TEMPORARY_LENGTH);
			for (int i = 0; i < TEMPORARY_LENGTH; i++) {
				password.append(all.charAt(random.nextInt(all.length())));
			}
			String value = password.toString();
			if (containsAny(value, LETTERS) && containsAny(value, DIGITS) && containsAny(value, SYMBOLS)) {
				return value;
			}
		}
	}

	private static boolean containsAny(String value, String candidates) {
		return value.chars().anyMatch(c -> candidates.indexOf(c) >= 0);
	}

}
