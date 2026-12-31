package com.uranus.school.developer;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** API 키의 호출 수. DatabaseScope 안에서 호출해야 한다. */
@Repository
class ApiKeyUsageRepository {

	static final int PER_MINUTE = 60;

	static final int PER_DAY = 10_000;

	static final int SHOWN_DAYS = 30;

	private static final String TODAY = "cast(now() at time zone 'Asia/Seoul' as date)";

	private final JdbcClient jdbc;

	ApiKeyUsageRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	record Day(LocalDate date, int calls) {
	}

	/** 제한을 넘지 않을 때만 센다. 동시에 와도 같은 행을 차례로 고치므로 제한을 넘지 않는다. */
	boolean count(UUID keyId) {
		return jdbc.sql("""
				insert into api_key_usage as u (key_id, day, calls, minute, minute_calls)
				values (:keyId, %s, 1, date_trunc('minute', now()), 1)
				on conflict (key_id, day) do update
				set calls = u.calls + 1, minute = excluded.minute,
				    minute_calls = case when u.minute = excluded.minute then u.minute_calls + 1 else 1 end
				where u.calls < :perDay and (u.minute <> excluded.minute or u.minute_calls < :perMinute)
				""".formatted(TODAY))
			.param("keyId", keyId)
			.param("perDay", PER_DAY)
			.param("perMinute", PER_MINUTE)
			.update() > 0;
	}

	boolean isDayFull(UUID keyId) {
		return jdbc.sql("select exists (select from api_key_usage where key_id = :keyId and day = " + TODAY
				+ " and calls >= :perDay)")
			.param("keyId", keyId)
			.param("perDay", PER_DAY)
			.query(Boolean.class)
			.single();
	}

	/** 오늘까지 30일. 호출하지 않은 날은 0이다. */
	List<Day> days(UUID keyId) {
		return jdbc.sql("""
				select d.date, coalesce(u.calls, 0) as calls
				from (select %1$s - g as date from generate_series(0, :days - 1) g) d
				left join api_key_usage u on u.key_id = :keyId and u.day = d.date
				order by d.date
				""".formatted(TODAY))
			.param("keyId", keyId)
			.param("days", SHOWN_DAYS)
			.query(Day.class)
			.list();
	}

}
