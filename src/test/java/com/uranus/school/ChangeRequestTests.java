package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.database.DatabaseScope;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;

class ChangeRequestTests extends PublishedWeek {

	@Autowired
	private DatabaseScope scope;

	@Autowired
	private JdbcClient jdbc;

	@Test
	void aSubstitutionNeedsTheSubstituteAndTheAdmin() {
		Response requested = requestSubstitution(park);
		assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
		String id = requested.text("id");
		assertThat(requested.text("kind")).isEqualTo("SUBSTITUTION");
		assertThat(requested.text("status")).isEqualTo("PEER_PENDING");
		assertThat(requested.text("lesson")).isEqualTo("국어");
		assertThat(requested.body().path("classes").toString()).isEqualTo("[\"1-1\"]");
		assertThat(requested.body().path("substitute").path("name").asString()).isEqualTo("박지훈");
		assertThat(requestSubstitution(park).text("code")).isEqualTo("REQUEST_IN_PROGRESS");
		assertThat(teachers(MONDAY)).as("아직 그대로").isEqualTo("[\"이*연\"]");

		assertThat(approve(id).text("code")).as("수락하기 전").isEqualTo("REQUEST_CLOSED");
		assertThat(answer(leeToken, id, "acceptance").status()).as("신청한 사람은 수락할 수 없다").isEqualTo(404);
		assertThat(answer(parkToken, id, "acceptance").text("status")).isEqualTo("ADMIN_PENDING");
		assertThat(api.newsKinds(school.adminToken())).containsExactly("SUBSTITUTION_ACCEPTED");
		assertThat(approve(id).text("status")).isEqualTo("APPLIED");

		assertThat(teachers(MONDAY)).isEqualTo("[\"박*훈\"]");
		assertThat(admin(HttpMethod.GET, "/substitutions", null).body().get(0).path("reason").asString()).isEqualTo("학회 참석");
		assertThat(api.newsKinds(parkToken)).startsWith("SUBSTITUTION_ASSIGNED", "SUBSTITUTION_REQUESTED");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("SUBSTITUTION_ASSIGNED");
		assertThat(studentNews(1).toString()).doesNotContain("REQUESTED").doesNotContain("ACCEPTED");
		assertThat(api.get("/teacher/news", parkToken).body().toString()).doesNotContain("학회");
		assertThat(requestSubstitution(park).text("code")).as("이미 배정한 수업").isEqualTo("TEACHER_BUSY");
		assertThat(requestSubstitution(login("새 교사")).text("code")).isEqualTo("ALREADY_SUBSTITUTED");

		String substitution = admin(HttpMethod.GET, "/substitutions", null).body().get(0).path("id").asString();
		admin(HttpMethod.DELETE, "/substitutions/" + substitution, null);
		assertThat(mine(leeToken).get(0).path("status").asString()).as("승인한 대강을 관리자가 취소했다").isEqualTo("CANCELLED");
		assertThat(requestSubstitution(park).status()).as("다시 신청할 수 있다").isEqualTo(201);
	}

	@Test
	void aMakeupNeedsOnlyTheAdmin() {
		Response requested = requestMakeup(2, null);
		assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
		String id = requested.text("id");
		assertThat(requested.text("status")).isEqualTo("ADMIN_PENDING");
		assertThat(requested.body().path("substitute").isNull()).isTrue();
		assertThat(requested.body().path("classes").toString()).isEqualTo("[\"1-1\"]");
		assertThat(requestMakeup(2, null).text("code")).isEqualTo("REQUEST_IN_PROGRESS");
		assertThat(requestMakeup(1, null).text("code")).as("수학 시간").isEqualTo("CLASS_BUSY");
		assertThat(api.newsKinds(school.adminToken())).containsExactly("MAKEUP_REQUESTED");
		assertThat(mine(parkToken).size()).as("다른 교사에게는 보이지 않는다").isZero();
		assertThat(answer(parkToken, id, "withdrawal").status()).isEqualTo(404);

		assertThat(approve(id).text("status")).isEqualTo("APPLIED");
		assertThat(subjects(student(1, TUESDAY).path("lessons"))).containsExactly("수학", "국어");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("MAKEUP_ADDED");
		assertThat(approve(id).text("code")).isEqualTo("REQUEST_CLOSED");

		assertThat(close(TUESDAY, null, null, List.of(), true).status()).isEqualTo(201);
		assertThat(mine(leeToken).get(0).path("status").asString()).as("휴일이 되어 없어졌다").isEqualTo("CANCELLED");
	}

	@Test
	void canBeRefusedReturnedOrWithdrawn() {
		String refused = requestSubstitution(park).text("id");
		Response rejected = api.post("/teacher/requests/" + refused + "/rejection", parkToken, Map.of("note", "그날은 어려워요"));
		assertThat(rejected.text("status")).isEqualTo("REJECTED");
		assertThat(rejected.text("note")).isEqualTo("그날은 어려워요");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("SUBSTITUTION_REJECTED");

		String returned = requestSubstitution(park).text("id");
		answer(parkToken, returned, "acceptance");
		assertThat(admin(HttpMethod.POST, "/requests/" + returned + "/return", Map.of("note", "다른 분으로")).text("status"))
			.isEqualTo("RETURNED");
		assertThat(api.newsKinds(parkToken).getFirst()).as("수락한 교사에게도 알린다").isEqualTo("SUBSTITUTION_RETURNED");

		String makeup = requestMakeup(3, null).text("id");
		assertThat(admin(HttpMethod.POST, "/requests/" + makeup + "/return", Map.of()).text("status")).isEqualTo("RETURNED");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("MAKEUP_RETURNED");

		String withdrawn = requestSubstitution(park).text("id");
		assertThat(answer(leeToken, withdrawn, "withdrawal").text("status")).isEqualTo("CANCELLED");
		assertThat(answer(parkToken, withdrawn, "acceptance").text("code")).isEqualTo("REQUEST_CLOSED");

		String expired = requestSubstitution(park).text("id");
		scope.school(UUID.fromString(school.id()),
				() -> jdbc.sql("update change_request set expires_at = now() where id = :id")
					.param("id", UUID.fromString(expired))
					.update());
		assertThat(answer(parkToken, expired, "acceptance").text("code")).isEqualTo("REQUEST_CLOSED");
		assertThat(admin(HttpMethod.GET, "/requests", null).body().valueStream().map(item -> item.path("status").asString()))
			.containsExactly("EXPIRED", "CANCELLED", "RETURNED", "RETURNED", "REJECTED");
		assertThat(api.get("/admin/requests", leeToken).status()).isEqualTo(403);
	}

	@Test
	void isNotAppliedWhenTheTimetableChangedMeanwhile() {
		String substitution = requestSubstitution(park).text("id");
		answer(parkToken, substitution, "acceptance");
		String makeup = requestMakeup(2, null).text("id");
		assertThat(close(MONDAY, 1, 1, FIRST_GRADE, false).status()).isEqualTo(201);
		assertThat(admin(HttpMethod.POST, "/makeups", Map.of("date", TUESDAY.toString(), "period", 2, "grade", 1, "number", 1,
				"subjectId", subjectId("수학"), "teacherId", park)).status()).isEqualTo(201);

		Response failed = approve(substitution);
		assertThat(failed.text("status")).isEqualTo("CANCELLED");
		assertThat(failed.text("note")).contains("그사이").contains("없어졌습니다");
		assertThat(api.newsKinds(parkToken).getFirst()).isEqualTo("SUBSTITUTION_FAILED");
		assertThat(approve(makeup).text("note")).contains("다른 수업이 있는 학급");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("MAKEUP_FAILED");
		assertThat(subjects(student(1, TUESDAY).path("lessons"))).containsExactly("수학", "수학");
	}

	@Test
	void rejectsRequestsThatCannotBeApplied() {
		assertThat(requestSubstitution(kim).text("code")).as("로그인할 수 없는 교사").isEqualTo("NO_ACCOUNT");
		assertThat(requestSubstitution(choi).text("code")).as("같은 시간에 영어가 있다").isEqualTo("TEACHER_BUSY");
		assertThat(requestSubstitution(parkToken, block("국어", 1), MONDAY, lee).status()).as("남의 수업").isEqualTo(400);
		assertThat(requestSubstitution(leeToken, block("국어", 1), MONDAY.minusWeeks(2), park).text("code"))
			.isEqualTo("LESSON_STARTED");
		assertThat(requestSubstitution(school.adminToken(), block("국어", 1), MONDAY, park).status()).as("교사가 아닌 관리자")
			.isEqualTo(403);
		assertThat(api.post("/teacher/requests/makeup", leeToken, Map.of("date", TUESDAY.toString(), "period", 2, "grade", 1,
				"number", 1, "subjectId", subjectId("국어"), "reason", " ")).status()).as("사유 없음").isEqualTo(400);

		String room = create("/rooms", Map.of("name", "과학실", "type", "특별실"));
		Response withRoom = requestMakeup(2, room);
		assertThat(withRoom.text("room")).isEqualTo("과학실");
		assertThat(admin(HttpMethod.DELETE, "/rooms/" + room, null).body().path("usages").toString()).contains("보강 신청");
		JsonNode directory = api.get("/teacher/directory", leeToken).body();
		assertThat(directory.path("subjects").valueStream().map(item -> item.path("name").asString())).contains("국어", "수학");
	}

	private Response requestSubstitution(String substitute) {
		return requestSubstitution(leeToken, block("국어", 1), MONDAY, substitute);
	}

	private Response requestSubstitution(String token, String block, LocalDate date, String substitute) {
		return api.post("/teacher/requests/substitution", token,
				Map.of("blockId", block, "date", date.toString(), "substituteId", substitute, "reason", "학회 참석"));
	}

	/** 이서연이 화요일에 1-1의 국어를 한 번 더 한다. */
	private Response requestMakeup(int period, String room) {
		Map<String, Object> body = new HashMap<>(Map.of("date", TUESDAY.toString(), "period", period, "grade", 1, "number", 1,
				"subjectId", subjectId("국어"), "reason", "진도 보충"));
		body.put("roomId", room);
		return api.post("/teacher/requests/makeup", leeToken, body);
	}

	private Response answer(String token, String id, String action) {
		return api.post("/teacher/requests/" + id + "/" + action, token, action.equals("rejection") ? Map.of() : null);
	}

	private Response approve(String id) {
		return admin(HttpMethod.POST, "/requests/" + id + "/approval", null);
	}

	private JsonNode mine(String token) {
		return api.get("/teacher/requests", token).body();
	}

	/** 월요일 1교시 국어를 하는 교사. */
	private String teachers(LocalDate date) {
		return student(1, date).path("lessons").get(0).path("sections").get(0).path("teachers").toString();
	}

	/** 로그인할 수 있는 새 교사. */
	private String login(String name) {
		String id = teacher(name);
		login(id, "new.teacher");
		return id;
	}

}
