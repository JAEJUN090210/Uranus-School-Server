package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import com.uranus.school.ApiClient.TestSchool;
import com.uranus.school.database.DatabaseScope;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** SQL에 학교 조건을 빠뜨려도 DB가 다른 학교의 행을 막는지 확인한다. */
@IntegrationTest
class DatabaseScopeTests {

	@Autowired
	private ApiClient api;

	@Autowired
	private DatabaseScope scope;

	@Autowired
	private JdbcClient jdbc;

	@Test
	void queryWithoutSchoolConditionSeesOnlyTheScopedSchool() {
		UUID first = UUID.fromString(api.newSchool().id());
		api.newSchool();

		assertThat(scope.school(first,
				() -> jdbc.sql("select distinct school_id from account").query(UUID.class).list()))
			.containsExactly(first);
		assertThat(scope.school(first, () -> jdbc.sql("select id from school").query(UUID.class).list()))
			.containsExactly(first);
	}

	@Test
	void nothingIsVisibleOutsideAScope() {
		api.newSchool();

		assertThat(jdbc.sql("select count(*) from account").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("select count(*) from school").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("select count(*) from auth_session").query(Long.class).single()).isZero();
	}

	@Test
	void cannotWriteIntoAnotherSchool() {
		UUID first = UUID.fromString(api.newSchool().id());
		TestSchool second = api.newSchool();

		assertThatThrownBy(() -> scope.school(first, () -> jdbc.sql("""
				insert into account (school_id, role, login_id, name, password_hash)
				values (cast(:schoolId as uuid), 'TEACHER', 'intruder', '침입', 'x')
				""").param("schoolId", second.id()).update())).isInstanceOf(DataAccessException.class)
			.hasMessageContaining("row-level security");
	}

	/** 새 테이블을 만들면서 행 보안을 빠뜨리면 실패한다. */
	@Test
	void everyTableHasRowLevelSecurity() {
		assertThat(jdbc.sql("""
				select relname from pg_class
				where relnamespace = 'public'::regnamespace and relkind = 'r' and relname <> 'flyway_schema_history'
				  and (not relrowsecurity or not exists (select from pg_policy where polrelid = pg_class.oid))
				""").query(String.class).list()).isEmpty();
	}

	@Test
	void scopesCannotBeNested() {
		UUID school = UUID.fromString(api.newSchool().id());

		assertThatThrownBy(() -> scope.platform(() -> scope.school(school, () -> null)))
			.isInstanceOf(IllegalStateException.class);
	}

}
