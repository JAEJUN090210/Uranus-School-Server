package com.uranus.school.school;

import java.security.SecureRandom;
import java.util.Locale;

public final class SchoolCodes {

	/** 헷갈리기 쉬운 0, O, 1, I, L은 쓰지 않는다. */
	private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

	private static final int LENGTH = 8;

	private static final SecureRandom RANDOM = new SecureRandom();

	private SchoolCodes() {
	}

	static String generate() {
		StringBuilder code = new StringBuilder(LENGTH);
		for (int i = 0; i < LENGTH; i++) {
			code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
		}
		return code.toString();
	}

	public static String normalize(String input) {
		return input.strip().toUpperCase(Locale.ROOT);
	}

}
