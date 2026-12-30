package com.uranus.school.viewing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class CodeAttemptsTests {

	private static final String SCHOOL = "203.0.113.5";

	private Instant now = Instant.parse("2027-03-02T00:00:00Z");

	private final CodeAttempts attempts = new CodeAttempts(clock());

	@Test
	void blocksAnAddressThatKeepsGuessing() {
		fail(SCHOOL, CodeAttempts.MAX_FAILURES);
		assertThat(attempts.isBlocked(SCHOOL, "GUESS")).as("10번까지는 괜찮다").isFalse();

		fail(SCHOOL, 1);

		assertThat(attempts.isBlocked(SCHOOL, "GUESS")).isTrue();
		assertThat(attempts.isBlocked("198.51.100.7", "GUESS")).as("다른 주소는 막지 않는다").isFalse();
		now = now.plus(CodeAttempts.BLOCK);
		assertThat(attempts.isBlocked(SCHOOL, "GUESS")).as("시간이 지나면 풀린다").isFalse();
	}

	@Test
	void forgetsFailuresAfterAMinute() {
		fail(SCHOOL, CodeAttempts.MAX_FAILURES);
		now = now.plus(CodeAttempts.WINDOW);

		fail(SCHOOL, CodeAttempts.MAX_FAILURES);

		assertThat(attempts.isBlocked(SCHOOL, "GUESS")).isFalse();
	}

	@Test
	void keepsServingCodesAlreadyUsedFromTheSameAddress() {
		attempts.succeeded(SCHOOL, "REALCODE");

		fail(SCHOOL, CodeAttempts.MAX_FAILURES + 1);

		assertThat(attempts.isBlocked(SCHOOL, "REALCODE")).as("같은 학교의 다른 학생은 계속 볼 수 있다").isFalse();
	}

	@Test
	void doesNotBlockTheSchoolWhenManyAppsSendTheOldCode() {
		attempts.succeeded(SCHOOL, "OLDCODE1");
		for (int i = 0; i < 300; i++) {
			attempts.failed(SCHOOL, "OLDCODE1");
		}

		assertThat(attempts.isBlocked(SCHOOL, "NEWCODE1")).as("새 코드를 입력할 수 있다").isFalse();
	}

	@Test
	void treatsAnIpv6NetworkAsOneAddress() {
		fail("2001:db8:1:2::1", CodeAttempts.MAX_FAILURES + 1);

		assertThat(attempts.isBlocked("2001:db8:1:2:aaaa::9", "GUESS")).isTrue();
		assertThat(attempts.isBlocked("2001:db8:1:3::1", "GUESS")).isFalse();
	}

	private void fail(String address, int times) {
		for (int i = 0; i < times; i++) {
			attempts.failed(address, "WRONG" + i);
		}
	}

	private Clock clock() {
		InstantSource source = () -> now;
		return source.withZone(ZoneOffset.UTC);
	}

}
