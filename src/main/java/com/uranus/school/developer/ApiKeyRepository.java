package com.uranus.school.developer;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.uranus.school.developer.ApiKey.Calls;
import com.uranus.school.developer.ApiKey.Owner;
import com.uranus.school.developer.ApiKey.Request;
import com.uranus.school.developer.ApiKey.SchoolName;
import com.uranus.school.developer.ApiKey.Status;
import com.uranus.school.open.ApiPermission;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** API 키와 신청. DatabaseScope 안에서 호출하며, 범위에 따라 보이는 키가 정해진다. */
@Repository
class ApiKeyRepository {

	private static final String SELECT = """
			select k.id, k.name, k.secret_hint, k.permissions, k.created_at,
			       k.school_stopped_at, k.school_stop_reason, k.operator_stopped_at, k.operator_stop_reason,
			       d.id as developer_id, d.github_login, d.name as developer_name,
			       s.id as school_id, s.name as school_name,
			       r.id as request_id, r.permissions as requested, r.purpose, r.status, r.reason,
			       r.created_at as requested_at, r.decided_at, u.today, u.recent
			from api_key k
			join developer d on d.id = k.developer_id
			join school s on s.id = k.school_id
			left join lateral (
			    select * from api_key_request where key_id = k.id order by created_at desc, id desc limit 1
			) r on true
			cross join lateral (
			    select coalesce(sum(calls) filter (where day = t.today), 0) as today, coalesce(sum(calls), 0) as recent
			    from api_key_usage, (select cast(now() at time zone 'Asia/Seoul' as date) as today) t
			    where key_id = k.id and day > t.today - %d
			) u
			""".formatted(ApiKeyUsageRepository.SHOWN_DAYS);

	private static final String ORDER = " order by k.created_at desc, k.id desc";

	private final JdbcClient jdbc;

	ApiKeyRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	UUID insert(UUID developerId, UUID schoolId, String name, String secretHash, String hint) {
		return jdbc.sql("""
				insert into api_key (developer_id, school_id, name, secret_hash, secret_hint)
				values (:developerId, :schoolId, :name, :hash, :hint) returning id
				""")
			.param("developerId", developerId)
			.param("schoolId", schoolId)
			.param("name", name)
			.param("hash", secretHash)
			.param("hint", hint)
			.query(UUID.class)
			.single();
	}

	/** 키로 조회할 때 확인할 것. */
	record Credential(UUID id, UUID schoolId, Set<ApiPermission> permissions, boolean stopped, boolean blocked) {
	}

	Optional<Credential> findBySecret(String secretHash) {
		return jdbc.sql("""
				select k.id, k.school_id, k.permissions, d.blocked_at is not null as blocked,
				       k.school_stopped_at is not null or k.operator_stopped_at is not null as stopped
				from api_key k join developer d on d.id = k.developer_id
				where k.secret_hash = :hash
				""")
			.param("hash", secretHash)
			.query((rs, _) -> new Credential(rs.getObject("id", UUID.class), rs.getObject("school_id", UUID.class),
					permissions(rs, "permissions"), rs.getBoolean("stopped"), rs.getBoolean("blocked")))
			.optional();
	}

	Optional<ApiKey> find(UUID id) {
		return jdbc.sql(SELECT + "where k.id = :id").param("id", id).query(this::key).optional();
	}

	List<ApiKey> findAll() {
		return jdbc.sql(SELECT + ORDER).query(this::key).list();
	}

	/** 신청한 적이 있는 키. 학생 앱과 같은 조회만 하는 키는 학교가 다룰 것이 없다. */
	List<ApiKey> findRequested() {
		return jdbc.sql(SELECT + "where r.id is not null" + ORDER).query(this::key).list();
	}

	int count() {
		return jdbc.sql("select count(*) from api_key").query(Integer.class).single();
	}

	/** 같은 키를 동시에 바꾸지 못하게 잠근다. 범위 밖의 키이면 false. */
	boolean lock(UUID id) {
		return jdbc.sql("select id from api_key where id = :id for update").param("id", id).query(UUID.class)
			.optional()
			.isPresent();
	}

	void updateSecret(UUID id, String secretHash, String hint) {
		jdbc.sql("update api_key set secret_hash = :hash, secret_hint = :hint where id = :id")
			.param("id", id)
			.param("hash", secretHash)
			.param("hint", hint)
			.update();
	}

	void grant(UUID id, Set<ApiPermission> permissions) {
		jdbc.sql("""
				update api_key set permissions = array(
				    select distinct unnest(permissions || string_to_array(:permissions, ',')))
				where id = :id
				""").param("id", id).param("permissions", join(permissions)).update();
	}

	void setSchoolStop(UUID id, boolean stopped, String reason) {
		jdbc.sql("""
				update api_key set school_stopped_at = case when :stopped then now() end, school_stop_reason = :reason
				where id = :id
				""").param("id", id).param("stopped", stopped).param("reason", reason).update();
	}

	void setOperatorStop(UUID id, boolean stopped, String reason) {
		jdbc.sql("""
				update api_key set operator_stopped_at = case when :stopped then now() end, operator_stop_reason = :reason
				where id = :id
				""").param("id", id).param("stopped", stopped).param("reason", reason).update();
	}

	void delete(UUID id) {
		jdbc.sql("delete from api_key where id = :id").param("id", id).update();
	}

	void insertRequest(UUID keyId, Set<ApiPermission> permissions, String purpose) {
		jdbc.sql("""
				insert into api_key_request (school_id, key_id, permissions, purpose)
				select school_id, id, string_to_array(:permissions, ','), :purpose from api_key where id = :keyId
				""")
			.param("keyId", keyId)
			.param("permissions", join(permissions))
			.param("purpose", purpose)
			.update();
	}

	boolean deletePendingRequest(UUID keyId) {
		return jdbc.sql("delete from api_key_request where key_id = :keyId and status = 'PENDING'")
			.param("keyId", keyId)
			.update() > 0;
	}

	Optional<UUID> keyOfRequest(UUID requestId) {
		return jdbc.sql("select key_id from api_key_request where id = :id")
			.param("id", requestId)
			.query(UUID.class)
			.optional();
	}

	/** 기다리던 신청이 아니면 false. */
	boolean decide(UUID requestId, Status status, UUID accountId, String reason) {
		return jdbc.sql("""
				update api_key_request
				set status = :status, decided_by = :accountId, decided_at = now(), reason = :reason
				where id = :id and status = 'PENDING'
				""")
			.param("id", requestId)
			.param("status", status.name())
			.param("accountId", accountId)
			.param("reason", reason)
			.update() > 0;
	}

	private static String join(Collection<ApiPermission> permissions) {
		return permissions.stream().map(Enum::name).collect(Collectors.joining(","));
	}

	private ApiKey key(ResultSet rs, int row) throws SQLException {
		UUID requestId = rs.getObject("request_id", UUID.class);
		Request request = requestId == null ? null
				: new Request(requestId, permissions(rs, "requested"), rs.getString("purpose"),
						Status.valueOf(rs.getString("status")), rs.getString("reason"),
						rs.getObject("requested_at", OffsetDateTime.class),
						rs.getObject("decided_at", OffsetDateTime.class));
		return new ApiKey(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("secret_hint"),
				new Owner(rs.getObject("developer_id", UUID.class), rs.getString("github_login"),
						rs.getString("developer_name")),
				new SchoolName(rs.getObject("school_id", UUID.class), rs.getString("school_name")),
				permissions(rs, "permissions"), request, new Calls(rs.getInt("today"), rs.getInt("recent")),
				Stop.of(rs.getObject("school_stopped_at", OffsetDateTime.class), rs.getString("school_stop_reason")),
				Stop.of(rs.getObject("operator_stopped_at", OffsetDateTime.class),
						rs.getString("operator_stop_reason")),
				rs.getObject("created_at", OffsetDateTime.class));
	}

	/** 늘 같은 순서로 보여준다. */
	private static Set<ApiPermission> permissions(ResultSet rs, String column) throws SQLException {
		return Arrays.stream((String[]) rs.getArray(column).getArray())
			.map(ApiPermission::valueOf)
			.collect(Collectors.toCollection(() -> EnumSet.noneOf(ApiPermission.class)));
	}

}
