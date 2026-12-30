package com.uranus.school.viewing;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 학교 코드를 추측하지 못하게, 틀린 코드를 자주 보내는 주소를 잠시 막는다.
 * 학교는 인터넷 주소 하나를 함께 쓰므로 맞는 코드는 세지 않고, 막힌 동안에도 이미 맞게 쓰던 코드는 계속 쓸 수 있다.
 * 서버마다 따로 센다.
 */
@Component
class CodeAttempts {

	static final int MAX_FAILURES = 10;

	static final Duration WINDOW = Duration.ofMinutes(1);

	static final Duration BLOCK = Duration.ofMinutes(5);

	private static final int MAX_ADDRESSES = 10_000;

	private static final int MAX_KNOWN_CODES = 20;

	private static final class Attempts {

		private Instant windowStart = Instant.EPOCH;

		private int failures;

		private Instant blockedUntil = Instant.EPOCH;

		private final Set<String> knownCodes = new LinkedHashSet<>();

	}

	/** 오래 쓰지 않은 주소부터 잊어 메모리를 제한한다. */
	private final Map<String, Attempts> addresses = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Attempts> eldest) {
			return size() > MAX_ADDRESSES;
		}
	};

	private final Clock clock;

	@Autowired
	CodeAttempts() {
		this(Clock.systemUTC());
	}

	CodeAttempts(Clock clock) {
		this.clock = clock;
	}

	synchronized boolean isBlocked(String address, String code) {
		Attempts attempts = addresses.get(key(address));
		return attempts != null && clock.instant().isBefore(attempts.blockedUntil) && !attempts.knownCodes.contains(code);
	}

	synchronized void succeeded(String address, String code) {
		Set<String> known = addresses.computeIfAbsent(key(address), key -> new Attempts()).knownCodes;
		if (known.add(code) && known.size() > MAX_KNOWN_CODES) {
			known.remove(known.iterator().next());
		}
	}

	synchronized void failed(String address, String code) {
		Attempts attempts = addresses.computeIfAbsent(key(address), key -> new Attempts());
		Instant now = clock.instant();
		// 학교 코드를 바꾸면 예전 코드는 더 이상 맞는 코드가 아니다.
		attempts.knownCodes.remove(code);
		if (!now.isBefore(attempts.windowStart.plus(WINDOW))) {
			attempts.windowStart = now;
			attempts.failures = 0;
		}
		if (++attempts.failures > MAX_FAILURES) {
			attempts.blockedUntil = now.plus(BLOCK);
		}
	}

	/** IPv6는 한 사람이 수많은 주소를 쓸 수 있으므로 앞 64비트가 같으면 같은 곳으로 본다. */
	private static String key(String address) {
		if (!address.contains(":")) {
			return address;
		}
		try {
			byte[] bytes = InetAddress.getByName(address).getAddress();
			return bytes.length == 16 ? HexFormat.of().formatHex(Arrays.copyOf(bytes, 8)) : address;
		}
		catch (UnknownHostException ex) {
			return address;
		}
	}

}
