package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

@IntegrationTest
class AccountManagementTests {

	@Autowired
	private ApiClient api;

	@Test
	void sameLoginIdIsAllowedOnlyInDifferentSchools() {
		TestSchool first = api.newSchool();
		TestSchool second = api.newSchool();

		assertThat(api.newTeacher(first, "kim.teacher").status()).isEqualTo(201);
		assertThat(api.newTeacher(second, "kim.teacher").status()).isEqualTo(201);
		assertThat(api.newTeacher(first, "Kim.Teacher").text("code")).isEqualTo("LOGIN_ID_TAKEN");
	}

	@Test
	void adminCannotManageTeachersOfAnotherSchool() {
		TestSchool first = api.newSchool();
		TestSchool second = api.newSchool();
		String teacherId = api.newTeacher(first, "teacher").body().path("account").path("id").asString();

		assertThat(api.post("/admin/accounts/" + teacherId + "/password-reset", second.adminToken(), null).status())
			.isEqualTo(404);
		assertThat(api.get("/admin/teachers", second.adminToken()).body().size()).isZero();
		assertThat(api.get("/admin/teachers", first.adminToken()).body().size()).isEqualTo(1);
	}

	@Test
	void rolesCannotUseEachOthersApis() {
		TestSchool school = api.newSchool();
		Response teacher = api.activate(school.code(), "teacher",
				api.newTeacher(school, "teacher").text("temporaryPassword"));

		assertThat(api.get("/admin/teachers", teacher.text("accessToken")).text("code")).isEqualTo("FORBIDDEN");
		assertThat(api.get("/operator/schools", school.adminToken()).status()).isEqualTo(403);
		assertThat(api.get("/admin/teachers", api.operatorToken()).status()).isEqualTo(403);
	}

	@Test
	void adminCannotManageAdminAccounts() {
		TestSchool school = api.newSchool();
		String adminId = api.get("/auth/me", school.adminToken()).text("id");

		assertThat(api.post("/admin/accounts/" + adminId + "/password-reset", school.adminToken(), null).status())
			.isEqualTo(404);
	}

	@Test
	void deactivatedTeacherIsLoggedOutUntilReactivated() {
		TestSchool school = api.newSchool();
		Response teacher = api.newTeacher(school, "teacher");
		String path = "/admin/accounts/" + teacher.body().path("account").path("id").asString() + "/active";
		Response session = api.activate(school.code(), "teacher", teacher.text("temporaryPassword"));

		assertThat(api.call(HttpMethod.PUT, path, school.adminToken(), Map.of("active", false)).status()).isEqualTo(200);
		assertThat(api.login(school.code(), "teacher", ApiClient.PASSWORD).status()).isEqualTo(401);
		assertThat(api.post("/auth/refresh", null, Map.of("refreshToken", session.text("refreshToken"))).status())
			.isEqualTo(401);

		api.call(HttpMethod.PUT, path, school.adminToken(), Map.of("active", true));
		assertThat(api.login(school.code(), "teacher", ApiClient.PASSWORD).status()).isEqualTo(200);
	}

	@Test
	void reissuedSchoolCodeReplacesTheOldOne() {
		TestSchool school = api.newSchool();

		String code = api.post("/admin/school/code", school.adminToken(), null).text("code");

		assertThat(code).matches("[2-9A-HJKMNP-Z]{8}").isNotEqualTo(school.code());
		assertThat(api.login(school.code(), "admin", ApiClient.PASSWORD).status()).isEqualTo(401);
		assertThat(api.login(code, "admin", ApiClient.PASSWORD).status()).isEqualTo(200);
	}

	@Test
	void invalidInputReportsTheField() {
		TestSchool school = api.newSchool();

		Response response = api.post("/admin/accounts", school.adminToken(),
				Map.of("teacherId", school.id(), "loginId", "한글"));

		assertThat(response.status()).isEqualTo(400);
		assertThat(response.body().path("fields").has("loginId")).isTrue();
	}

	@Test
	void operatorCannotCreateAdminForUnknownSchool() {
		assertThat(api.post("/operator/schools/00000000-0000-0000-0000-000000000000/admins", api.operatorToken(),
				Map.of("loginId", "admin", "name", "관리자")).status())
			.isEqualTo(404);
	}

}
