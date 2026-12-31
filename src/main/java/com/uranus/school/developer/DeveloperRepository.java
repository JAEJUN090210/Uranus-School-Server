package com.uranus.school.developer;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 개발자와 로그인. DatabaseScope 안에서 호출해야 한다. */
@Repository
class DeveloperRepository {

	private static final String SELECT = "select id, github_login, name, blocked_at, block_reason, created_at from developer ";

	private final JdbcClient jdbc;

	DeveloperRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 처음이면 가입하고, 아니면 바뀐 아이디와 이름을 맞춘다. */
	UUID save(GithubClient.User user) {
		return jdbc.sql("""
				insert into developer (github_id, github_login, name) values (:githubId, :login, :name)
				on conflict (github_id) do update set github_login = excluded.github_login, name = excluded.name
				returning id
				""")
			.param("githubId", user.id())
			.param("login", user.login())
			.param("name", user.name() == null || user.name().isBlank() ? user.login() : user.name())
			.query(UUID.class)
			.single();
	}

	Optional<Developer> find(UUID id) {
		return jdbc.sql(SELECT + "where id = :id").param("id", id).query(this::developer).optional();
	}

	/** 같은 개발자의 키를 동시에 만들지 못하게 잠근다. */
	Optional<Developer> findForUpdate(UUID id) {
		return jdbc.sql(SELECT + "where id = :id for update").param("id", id).query(this::developer).optional();
	}

	List<Developer> findAll() {
		return jdbc.sql(SELECT + "order by created_at desc, id desc").query(this::developer).list();
	}

	/** @param reason 제한을 풀 때는 null */
	void setBlock(UUID id, String reason) {
		jdbc.sql("""
				update developer
				set blocked_at = case when cast(:reason as text) is null then null else now() end,
				    block_reason = :reason
				where id = :id
				""").param("id", id).param("reason", reason).update();
	}

	UUID createSession(UUID developerId, String tokenHash, Duration ttl) {
		jdbc.sql("delete from developer_session where developer_id = :id and expires_at <= now()")
			.param("id", developerId)
			.update();
		return jdbc.sql("""
				insert into developer_session (developer_id, token_hash, expires_at)
				values (:id, :tokenHash, now() + make_interval(secs => :ttl)) returning id
				""")
			.param("id", developerId)
			.param("tokenHash", tokenHash)
			.param("ttl", (double) ttl.toSeconds())
			.query(UUID.class)
			.single();
	}

	/** 지금 토큰이 맞을 때만 새 토큰으로 바꾸고 개발자를 돌려준다. */
	Optional<UUID> rotateSession(UUID sessionId, String tokenHash, String newTokenHash, Duration ttl) {
		return jdbc.sql("""
				update developer_session
				set token_hash = :newTokenHash, expires_at = now() + make_interval(secs => :ttl)
				where id = :id and token_hash = :tokenHash and expires_at > now() returning developer_id
				""")
			.param("id", sessionId)
			.param("tokenHash", tokenHash)
			.param("newTokenHash", newTokenHash)
			.param("ttl", (double) ttl.toSeconds())
			.query(UUID.class)
			.optional();
	}

	void deleteSession(UUID sessionId) {
		jdbc.sql("delete from developer_session where id = :id").param("id", sessionId).update();
	}

	void deleteSession(UUID sessionId, String tokenHash) {
		jdbc.sql("delete from developer_session where id = :id and token_hash = :tokenHash")
			.param("id", sessionId)
			.param("tokenHash", tokenHash)
			.update();
	}

	private Developer developer(ResultSet rs, int row) throws SQLException {
		return new Developer(rs.getObject("id", UUID.class), rs.getString("github_login"), rs.getString("name"),
				Stop.of(rs.getObject("blocked_at", OffsetDateTime.class), rs.getString("block_reason")),
				rs.getObject("created_at", OffsetDateTime.class));
	}

}
