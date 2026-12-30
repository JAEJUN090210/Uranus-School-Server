package com.uranus.school.account;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** DatabaseScope 안에서 호출해야 한다. */
@Repository
public class AccountRepository {

	private static final String LOCKED = "coalesce(locked_until > now(), false) as locked";

	private static final String SELECT_ACCOUNT = "select id, school_id, role, login_id, name, password_hash, "
			+ "must_change_password, active, " + LOCKED + " from account ";

	private static final String VIEW_COLUMNS = "id, role, login_id, name, active, must_change_password, " + LOCKED;

	private final JdbcClient jdbc;

	AccountRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 동시에 들어온 로그인 시도가 실패 횟수를 건너뛰지 못하도록 행을 잠근다. */
	public Optional<Account> findByLoginIdForUpdate(UUID schoolId, String loginId) {
		return jdbc.sql(SELECT_ACCOUNT
				+ "where school_id is not distinct from cast(:schoolId as uuid) and login_id = :loginId for update")
			.param("schoolId", schoolId)
			.param("loginId", loginId)
			.query(Account.class)
			.optional();
	}

	public Optional<Account> findByIdForUpdate(UUID id) {
		return jdbc.sql(SELECT_ACCOUNT + "where id = :id for update").param("id", id).query(Account.class).optional();
	}

	public Optional<Account> findById(UUID id) {
		return jdbc.sql(SELECT_ACCOUNT + "where id = :id").param("id", id).query(Account.class).optional();
	}

	public List<AccountView> list(UUID schoolId, Role role) {
		return jdbc.sql("select " + VIEW_COLUMNS
				+ " from account where school_id = :schoolId and role = :role order by name, login_id")
			.param("schoolId", schoolId)
			.param("role", role.name())
			.query(AccountView.class)
			.list();
	}

	/** 학교의 관리자와 교사 계정 모두. */
	public List<AccountView> list(UUID schoolId) {
		return jdbc.sql("select " + VIEW_COLUMNS + " from account where school_id = :schoolId order by name, login_id")
			.param("schoolId", schoolId)
			.query(AccountView.class)
			.list();
	}

	public void updateName(UUID id, String name) {
		jdbc.sql("update account set name = :name where id = :id").param("id", id).param("name", name).update();
	}

	public boolean operatorExists() {
		return jdbc.sql("select exists (select from account where role = 'OPERATOR')").query(Boolean.class).single();
	}

	/** 같은 아이디가 이미 있으면 비어 있는 값을 반환한다. */
	public Optional<AccountView> insert(UUID schoolId, Role role, String loginId, String name, String passwordHash) {
		return jdbc.sql("""
				insert into account (school_id, role, login_id, name, password_hash)
				values (cast(:schoolId as uuid), :role, :loginId, :name, :passwordHash)
				on conflict (school_id, login_id) do nothing
				returning\s""" + VIEW_COLUMNS)
			.param("schoolId", schoolId)
			.param("role", role.name())
			.param("loginId", loginId)
			.param("name", name)
			.param("passwordHash", passwordHash)
			.query(AccountView.class)
			.optional();
	}

	/** 실패를 기록하고, 이번 실패로 로그인이 제한되었는지 반환한다. */
	public boolean recordFailure(UUID id, int maxAttempts, Duration lockDuration) {
		return jdbc.sql("""
				update account
				set failed_attempts = case when failed_attempts + 1 >= :max then 0 else failed_attempts + 1 end,
				    locked_until = case when failed_attempts + 1 >= :max
				                        then now() + make_interval(secs => :lockSeconds) end
				where id = :id
				returning locked_until is not null
				""")
			.param("id", id)
			.param("max", maxAttempts)
			.param("lockSeconds", (double) lockDuration.toSeconds())
			.query(Boolean.class)
			.single();
	}

	public void clearFailures(UUID id) {
		jdbc.sql("""
				update account set failed_attempts = 0, locked_until = null
				where id = :id and (failed_attempts > 0 or locked_until is not null)
				""").param("id", id).update();
	}

	public void updatePassword(UUID id, String passwordHash, boolean mustChange) {
		jdbc.sql("""
				update account
				set password_hash = :passwordHash, must_change_password = :mustChange,
				    failed_attempts = 0, locked_until = null
				where id = :id
				""")
			.param("id", id)
			.param("passwordHash", passwordHash)
			.param("mustChange", mustChange)
			.update();
	}

	public void updateActive(UUID id, boolean active) {
		jdbc.sql("update account set active = :active where id = :id").param("id", id).param("active", active).update();
	}

}
