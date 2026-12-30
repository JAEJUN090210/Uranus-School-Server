package com.uranus.school.auth;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** DatabaseScope 안에서 호출해야 한다. */
@Repository
public class SessionRepository {

	private final JdbcClient jdbc;

	SessionRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	record Session(UUID id, UUID accountId, UUID schoolId, String tokenHash) {
	}

	/** 새 세션을 만들면서 같은 계정의 만료된 세션을 정리한다. */
	UUID create(UUID accountId, UUID schoolId, String tokenHash, Duration ttl) {
		jdbc.sql("delete from auth_session where account_id = :accountId and expires_at <= now()")
			.param("accountId", accountId)
			.update();
		return jdbc.sql("""
				insert into auth_session (account_id, school_id, token_hash, expires_at)
				values (:accountId, cast(:schoolId as uuid), :tokenHash, now() + make_interval(secs => :ttl))
				returning id
				""")
			.param("accountId", accountId)
			.param("schoolId", schoolId)
			.param("tokenHash", tokenHash)
			.param("ttl", (double) ttl.toSeconds())
			.query(UUID.class)
			.single();
	}

	Optional<Session> findValid(UUID id) {
		return find(id, "");
	}

	Optional<Session> findValidForUpdate(UUID id) {
		return find(id, " for update");
	}

	private Optional<Session> find(UUID id, String suffix) {
		return jdbc.sql("select id, account_id, school_id, token_hash from auth_session "
				+ "where id = :id and expires_at > now()" + suffix)
			.param("id", id)
			.query(Session.class)
			.optional();
	}

	void rotate(UUID id, String tokenHash, Duration ttl) {
		jdbc.sql("""
				update auth_session set token_hash = :tokenHash, expires_at = now() + make_interval(secs => :ttl)
				where id = :id
				""")
			.param("id", id)
			.param("tokenHash", tokenHash)
			.param("ttl", (double) ttl.toSeconds())
			.update();
	}

	void delete(UUID id) {
		jdbc.sql("delete from auth_session where id = :id").param("id", id).update();
	}

	public void deleteByAccount(UUID accountId) {
		jdbc.sql("delete from auth_session where account_id = :accountId").param("accountId", accountId).update();
	}

}
