package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import javax.sql.DataSource;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class AuthTests {

	@Autowired
	private ApiClient api;

	@Autowired
	@FlywayDataSource
	private DataSource ownerDataSource;

	@Test
	void temporaryPasswordMustBeChangedBeforeUsingOtherApis() {
		TestSchool school = api.newSchool();
		String temporary = api.newTeacher(school, "teacher").text("temporaryPassword");

		Response login = api.login(school.code().toLowerCase(), "TEACHER", temporary);
		assertThat(login.status()).isEqualTo(200);
		assertThat(login.body().path("mustChangePassword").asBoolean()).isTrue();
		assertThat(api.get("/auth/me", login.text("accessToken")).status()).isEqualTo(200);
		Response blocked = api.get("/admin/teachers", login.text("accessToken"));
		assertThat(blocked.status()).isEqualTo(403);
		assertThat(blocked.text("code")).isEqualTo("PASSWORD_CHANGE_REQUIRED");

		Response changed = api.activate(school.code(), "teacher", temporary);
		assertThat(changed.body().path("mustChangePassword").asBoolean()).isFalse();
		assertThat(api.login(school.code(), "teacher", temporary).status()).isEqualTo(401);
		assertThat(refresh(login).status()).as("다른 기기의 세션은 끊긴다").isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Ab-1", "abcdefgh1", "abcdefg-", "1234567-", "한글비밀번호-1" })
	void rejectsWeakPasswords(String weak) {
		TestSchool school = api.newSchool();

		Response response = api.post("/auth/password", school.adminToken(),
				Map.of("currentPassword", ApiClient.PASSWORD, "newPassword", weak));

		assertThat(response.status()).isEqualTo(400);
		assertThat(response.text("code")).isEqualTo("PASSWORD_POLICY");
	}

	@Test
	void locksAfterTenFailuresAndUnlocksAfterThirtyMinutes() {
		TestSchool school = api.newSchool();
		for (int i = 1; i <= 9; i++) {
			assertThat(api.login(school.code(), "admin", "wrong").text("code")).isEqualTo("INVALID_CREDENTIALS");
		}
		assertThat(api.login(school.code(), "admin", "wrong").text("code")).isEqualTo("ACCOUNT_LOCKED");
		assertThat(api.login(school.code(), "admin", ApiClient.PASSWORD).status()).isEqualTo(429);

		moveLock(school, 29);
		assertThat(api.login(school.code(), "admin", ApiClient.PASSWORD).status()).isEqualTo(429);
		moveLock(school, 2);
		assertThat(api.login(school.code(), "admin", ApiClient.PASSWORD).status()).isEqualTo(200);
	}

	@Test
	void adminResetUnlocksAndLogsOutTeacher() {
		TestSchool school = api.newSchool();
		Response teacher = api.newTeacher(school, "teacher");
		Response session = api.activate(school.code(), "teacher", teacher.text("temporaryPassword"));
		for (int i = 0; i < 10; i++) {
			api.login(school.code(), "teacher", "wrong");
		}

		Response reset = api.post("/admin/teachers/" + teacher.body().path("account").path("id").asString()
				+ "/password-reset", school.adminToken(), null);

		assertThat(refresh(session).status()).isEqualTo(401);
		assertThat(api.login(school.code(), "teacher", reset.text("temporaryPassword")).status()).isEqualTo(200);
	}

	@Test
	void reusingRefreshTokenEndsTheSession() {
		TestSchool school = api.newSchool();
		Response login = api.login(school.code(), "admin", ApiClient.PASSWORD);

		Response refreshed = refresh(login);
		assertThat(refreshed.status()).isEqualTo(200);
		assertThat(api.get("/admin/school", refreshed.text("accessToken")).status()).isEqualTo(200);

		assertThat(refresh(login).status()).isEqualTo(401);
		assertThat(refresh(refreshed).status()).as("유출이 의심되면 새 토큰도 무효가 된다").isEqualTo(401);
	}

	@Test
	void logoutEndsTheSession() {
		TestSchool school = api.newSchool();
		Response login = api.login(school.code(), "admin", ApiClient.PASSWORD);

		assertThat(api.post("/auth/logout", null, Map.of("refreshToken", login.text("refreshToken"))).status())
			.isEqualTo(204);

		assertThat(refresh(login).status()).isEqualTo(401);
	}

	@Test
	void refreshWorksWithAnInvalidAccessTokenAttached() {
		TestSchool school = api.newSchool();
		Response login = api.login(school.code(), "admin", ApiClient.PASSWORD);

		assertThat(api.post("/auth/refresh", "expired", Map.of("refreshToken", login.text("refreshToken"))).status())
			.isEqualTo(200);
	}

	@Test
	void unknownSchoolAccountAndMissingTokenAreUnauthorized() {
		TestSchool school = api.newSchool();

		assertThat(api.login("ZZZZZZZZ", "admin", ApiClient.PASSWORD).text("code")).isEqualTo("INVALID_CREDENTIALS");
		assertThat(api.login(school.code(), "nobody", ApiClient.PASSWORD).text("code"))
			.isEqualTo("INVALID_CREDENTIALS");
		assertThat(api.get("/admin/school", null).text("code")).isEqualTo("UNAUTHENTICATED");
		assertThat(api.get("/admin/school", "broken").text("code")).isEqualTo("UNAUTHENTICATED");
	}

	private Response refresh(Response tokens) {
		return api.post("/auth/refresh", null, Map.of("refreshToken", tokens.text("refreshToken")));
	}

	private void moveLock(TestSchool school, int minutes) {
		JdbcClient.create(ownerDataSource)
			.sql("update account set locked_until = locked_until - make_interval(mins => :minutes) "
					+ "where school_id = cast(:schoolId as uuid)")
			.param("minutes", minutes)
			.param("schoolId", school.id())
			.update();
	}

}
