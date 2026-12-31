package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.OpenResponse;
import com.uranus.school.ApiClient.Response;
import com.uranus.school.database.DatabaseScope;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 외부 프로그램이 API 키로 하는 조회. */
class OpenApiTests extends PublishedWeek {

	private static final AtomicLong IDS = new AtomicLong(9_000_000);

	@Autowired
	private FakeGithub github;

	@Autowired
	private DatabaseScope scope;

	@Autowired
	private JdbcClient jdbc;

	private String developer;

	private String keyId;

	private String key;

	@BeforeEach
	void issueKey() {
		String code = UUID.randomUUID().toString();
		github.allow(code, IDS.incrementAndGet(), "open", "null");
		developer = api.post("/developer/auth/github", null,
				Map.of("code", code, "redirectUri", "http://localhost:3001/callback", "codeVerifier", "verifier"))
			.text("accessToken");
		Response created = api.post("/developer/keys", developer,
				Map.of("schoolCode", school.code(), "name", "시간표 위젯", "permissions", List.of()));
		key = created.text("secret");
		keyId = created.body().path("key").path("id").asString();
	}

	@Test
	void everyKeySeesWhatStudentsSee() {
		admin(HttpMethod.POST, "/closures", Map.of("date", TUESDAY.toString(), "wholeSchool", true, "targets",
				List.of(), "reason", "체육대회", "cancelChanges", false));
		api.post("/teacher/notices", leeToken, Map.of("title", "준비물", "body", "색연필", "wholeSchool", false,
				"targets", List.of(Map.of("grade", 1))));

		assertThat(get("/school").body().path("classes").size()).isEqualTo(2);
		for (String path : List.of("/timetable?grade=1&number=1&date=" + MONDAY, "/notices?grade=1&number=1",
				"/news?grade=1&number=1")) {
			OpenResponse open = get(path);
			assertThat(open.status()).as(path).isEqualTo(200);
			assertThat(open.body()).as("학생 앱과 같은 내용: " + path)
				.isEqualTo(api.student(path, school.code(), "10.5.0.1", null).body());
			assertThat(open.body().toString()).as(path).doesNotContain("이서연").doesNotContain("체육대회");
		}
		assertThat(get("/timetable?grade=1&number=1&date=" + MONDAY).body().toString()).contains("이*연");
		assertThat(get("/timetable?grade=9&number=9&date=" + MONDAY).status()).isEqualTo(404);
		assertThat(get("/timetable").status()).as("학년과 반이 없음").isEqualTo(400);

		OpenResponse first = get("/school");
		assertThat(api.open(HttpMethod.GET, "/school", key, school.code(), first.etag()).status()).isEqualTo(304);
	}

	@Test
	void otherViewsOpenOnlyWithTheirOwnPermission() {
		Map<String, List<String>> views = Map.of("TIMETABLES",
				List.of("/directory", "/teachers/" + lee + "/timetable", "/rooms/" + room() + "/timetable"), "MASTER_DATA",
				List.of("/subjects", "/rooms", "/teachers", "/terms", term + "/schedule", term + "/classes",
						term + "/teacher-conditions", term + "/lessons"),
				"CHANGES", List.of("/substitutions", "/swaps", "/makeups", "/closures"), "SETTINGS",
				List.of("/settings"), "DRAFTS", List.of(term + "/timetables", "/timetables/" + timetable));
		views.forEach((permission, paths) -> paths.forEach(path -> {
			OpenResponse refused = get(path);
			assertThat(refused.status()).as(path).isEqualTo(403);
			assertThat(refused.code()).as(path).isEqualTo("API_PERMISSION_REQUIRED");
			assertThat(refused.body().path("permission").asString()).as(path).isEqualTo(permission);
		}));

		views.keySet().forEach(granted -> {
			setPermissions(granted);
			views.forEach((permission, paths) -> paths.forEach(path -> assertThat(get(path).status())
				.as(granted + "만 승인받고 " + path)
				.isEqualTo(permission.equals(granted) ? 200 : 403)));
			clearUsage();
		});
	}

	@Test
	void approvalByTheSchoolOpensTheView() {
		assertThat(get("/settings").status()).isEqualTo(403);
		String request = api.post("/developer/keys/" + keyId + "/request", developer,
				Map.of("permissions", List.of("SETTINGS"), "purpose", "설정 표시"))
			.body()
			.path("request")
			.path("id")
			.asString();
		assertThat(get("/settings").status()).as("승인을 기다리는 동안").isEqualTo(403);

		admin(HttpMethod.POST, "/api-key-requests/" + request + "/approval", null);

		assertThat(get("/settings").body().path("teacherNameVisibility").asString()).isEqualTo("MASKED");
	}

	@Test
	void reasonsNeedTheirOwnPermission() {
		assertThat(admin(HttpMethod.POST, "/substitutions", Map.of("blockId", block("영어", 1), "date",
				MONDAY.toString(), "teacherId", choi, "substituteId", kim, "reason", "병가")).status()).isEqualTo(201);
		assertThat(admin(HttpMethod.POST, "/makeups", Map.of("date", TUESDAY.toString(), "period", 2, "grade", 1,
				"number", 1, "subjectId", subject("국어"), "teacherId", lee, "reason", "학회")).status()).isEqualTo(201);
		String swap = request();
		api.post("/teacher/swaps/" + swap + "/rejection", parkToken, Map.of("note", "시험 감독"));
		assertThat(close(FRIDAY, null, null, List.of(), false).status()).isEqualTo(201);
		List<String> paths = List.of("/substitutions", "/makeups", "/swaps", "/closures",
				"/teachers/" + kim + "/timetable?date=" + FRIDAY);

		setPermissions("CHANGES,TIMETABLES");
		for (String path : paths) {
			OpenResponse response = get(path);
			assertThat(response.status()).as(path).isEqualTo(200);
			assertThat(response.body().toString()).as(path)
				.contains("reason")
				.doesNotContain("병가", "학회", "출장", "시험 감독", "체육대회");
		}
		assertThat(get("/substitutions").body().get(0).path("substitute").path("name").asString()).as("이름은 가리지 않는다")
			.isEqualTo("김민수");

		setPermissions("CHANGES,TIMETABLES,CHANGE_REASONS");
		assertThat(get(paths.get(0)).body().toString()).contains("병가");
		assertThat(get(paths.get(1)).body().toString()).contains("학회");
		assertThat(get(paths.get(2)).body().toString()).contains("출장", "시험 감독");
		assertThat(get(paths.get(3)).body().toString()).contains("체육대회");
		assertThat(get(paths.get(4)).body().toString()).contains("체육대회");
	}

	@Test
	void accountsAndTheSchoolCodeAreNeverSent() {
		setPermissions("TIMETABLES,MASTER_DATA,CHANGES,CHANGE_REASONS,SETTINGS,DRAFTS");
		String account = admin(HttpMethod.GET, "/teachers", null).body()
			.valueStream()
			.filter(item -> item.path("id").asString().equals(lee))
			.findFirst()
			.orElseThrow()
			.path("accountId")
			.asString();
		assertThat(account).isNotBlank();

		assertThat(get("/teachers").body().toString()).contains("이서연").doesNotContain(account, "accountId");
		assertThat(get("/school").body().toString()).doesNotContain(school.code());
		assertThat(get("/accounts").status()).isEqualTo(404);
	}

	@Test
	void keysCannotChangeAnythingOrReachTheApps() {
		setPermissions("MASTER_DATA");
		for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE)) {
			assertThat(api.open(method, "/subjects", key, school.code(), null).status()).as(method.name()).isEqualTo(403);
		}
		assertThat(api.get("/admin/subjects", key).status()).as("앱의 API").isEqualTo(401);
		assertThat(api.open(HttpMethod.GET, "/subjects", school.adminToken(), school.code(), null).code())
			.as("앱의 로그인으로는 쓸 수 없다")
			.isEqualTo("INVALID_API_KEY");
	}

	@Test
	void needsBothTheKeyAndItsSchoolsCode() {
		assertThat(open(null, school.code()).code()).isEqualTo("INVALID_API_KEY");
		assertThat(open("uranus_wrong", school.code()).code()).isEqualTo("INVALID_API_KEY");
		assertThat(open(key, null).code()).isEqualTo("INVALID_REQUEST");
		assertThat(open(key, "WRONG234").code()).isEqualTo("SCHOOL_CODE_NOT_FOUND");
		assertThat(open(key, api.newSchool().code()).code()).isEqualTo("API_KEY_SCHOOL_MISMATCH");
		assertThat(open(key, school.code().toLowerCase()).status()).isEqualTo(200);

		String newCode = admin(HttpMethod.POST, "/school/code", null).text("code");
		assertThat(open(key, school.code()).code()).as("재발급하면 예전 코드는 바로 막힌다").isEqualTo("SCHOOL_CODE_NOT_FOUND");
		assertThat(open(key, newCode).status()).isEqualTo(200);
	}

	@Test
	void stoppedKeysAndBlockedDevelopersAreRefusedAtOnce() {
		String keyStop = "/operator/api-keys/" + keyId + "/stop";
		api.post(keyStop, api.operatorToken(), Map.of("reason", "확인 중"));
		assertThat(get("/school").code()).isEqualTo("API_KEY_STOPPED");
		api.call(HttpMethod.DELETE, keyStop, api.operatorToken(), null);
		assertThat(get("/school").status()).isEqualTo(200);

		api.post("/developer/keys/" + keyId + "/request", developer,
				Map.of("permissions", List.of("SETTINGS"), "purpose", "용도"));
		admin(HttpMethod.POST, "/api-keys/" + keyId + "/stop", Map.of());
		assertThat(get("/school").code()).as("학교가 중지").isEqualTo("API_KEY_STOPPED");
		admin(HttpMethod.DELETE, "/api-keys/" + keyId + "/stop", null);

		String block = "/operator/developers/" + api.get("/developer/me", developer).text("id") + "/block";
		api.post(block, api.operatorToken(), Map.of("reason", "이유"));
		assertThat(get("/school").code()).isEqualTo("DEVELOPER_BLOCKED");
		api.call(HttpMethod.DELETE, block, api.operatorToken(), null);

		String reissued = api.post("/developer/keys/" + keyId + "/secret", developer, null).text("secret");
		assertThat(get("/school").code()).as("예전 값").isEqualTo("INVALID_API_KEY");
		assertThat(open(reissued, school.code()).status()).isEqualTo(200);
		api.call(HttpMethod.DELETE, "/developer/keys/" + keyId, developer, null);
		assertThat(open(reissued, school.code()).code()).isEqualTo("INVALID_API_KEY");
	}

	@Test
	void countsCallsAndShowsThem() {
		get("/school");
		get("/settings");
		open(key, "WRONG234");

		JsonNode mine = api.get("/developer/keys", developer).body().get(0);
		assertThat(mine.path("calls").path("today").asInt()).as("학교 코드가 틀린 것은 세지 않는다").isEqualTo(2);
		usage("day = day - 1");
		usage("calls = 5");
		get("/school");
		mine = api.get("/developer/keys", developer).body().get(0);
		assertThat(mine.path("calls").toString()).isEqualTo("{\"today\":1,\"recent\":6}");

		JsonNode days = api.get("/developer/keys/" + keyId + "/usage", developer).body();
		assertThat(days.size()).isEqualTo(30);
		assertThat(days.get(29).path("calls").asInt()).as("오늘").isEqualTo(1);
		assertThat(days.get(28).path("calls").asInt()).isEqualTo(5);
		assertThat(days.get(0).path("calls").asInt()).isZero();
		assertThat(api.get("/developer/keys/" + UUID.randomUUID() + "/usage", developer).status()).isEqualTo(404);
	}

	@Test
	void limitsCallsPerMinuteAndPerDay() throws InterruptedException {
		// 시험하는 동안 분이 바뀌지 않게 한다.
		if (LocalTime.now().getSecond() > 55) {
			Thread.sleep(6_000);
		}
		get("/school");
		usage("minute_calls = 59");
		assertThat(get("/school").status()).as("60번째").isEqualTo(200);
		OpenResponse limited = get("/school");
		assertThat(limited.status()).isEqualTo(429);
		assertThat(limited.code()).isEqualTo("API_MINUTE_LIMIT");
		assertThat(Integer.parseInt(limited.retryAfter())).isBetween(1, 60);

		usage("minute = minute - interval '1 minute'");
		assertThat(get("/school").status()).as("다음 분").isEqualTo(200);

		usage("calls = 9999, minute_calls = 0");
		assertThat(get("/school").status()).as("10,000번째").isEqualTo(200);
		limited = get("/school");
		assertThat(limited.code()).isEqualTo("API_DAILY_LIMIT");
		assertThat(Integer.parseInt(limited.retryAfter())).isBetween(1, 86_401);
		assertThat(api.get("/developer/keys", developer).body().get(0).path("calls").path("today").asInt())
			.as("막은 것은 세지 않는다")
			.isEqualTo(10_000);
	}

	private OpenResponse get(String path) {
		return api.open(HttpMethod.GET, path, key, school.code(), null);
	}

	private OpenResponse open(String secret, String schoolCode) {
		return api.open(HttpMethod.GET, "/school", secret, schoolCode, null);
	}

	private String room() {
		return create("/rooms", Map.of("name", "과학실", "type", "특별실"));
	}

	private String subject(String name) {
		return admin(HttpMethod.GET, "/subjects", null).body()
			.valueStream()
			.filter(item -> item.path("name").asString().equals(name))
			.findFirst()
			.orElseThrow()
			.path("id")
			.asString();
	}

	/** 승인하는 과정은 DeveloperTests에서 확인하므로 결과만 만든다. */
	private void setPermissions(String permissions) {
		scope.platform(() -> jdbc.sql("""
				update api_key set permissions = string_to_array(:permissions, ',') where id = cast(:id as uuid)
				""").param("permissions", permissions).param("id", keyId).update());
	}

	private void usage(String change) {
		scope.platform(() -> jdbc.sql("update api_key_usage set " + change + " where key_id = cast(:id as uuid)")
			.param("id", keyId)
			.update());
	}

	private void clearUsage() {
		scope.platform(() -> jdbc.sql("delete from api_key_usage where key_id = cast(:id as uuid)")
			.param("id", keyId)
			.update());
	}

}
