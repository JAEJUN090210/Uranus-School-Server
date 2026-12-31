package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

/** 1-1은 월요일 1교시에 국어(이서연), 2-1은 같은 시간에 수학(박지훈)을 한다. 최유진은 월요일 1교시에 수업할 수 없다. */
@IntegrationTest
class SubstitutionTests {

	private static final LocalDate MONDAY = LocalDate.of(2090, 3, 6);

	@Autowired
	private ApiClient api;

	private TestSchool school;

	private String term;

	private String lee;

	private String park;

	private String kim;

	private String choi;

	private String timetable;

	private String korean;

	@BeforeEach
	void publishTimetable() {
		school = api.newSchool();
		openTerm(2090, LocalDate.of(2090, 3, 2));
	}

	private void openTerm(int year, LocalDate startsOn) {
		term = "/terms/" + create("/terms", Map.of("schoolYear", year, "semester", 1, "startsOn", startsOn.toString(),
				"endsOn", startsOn.plusMonths(4).toString()));
		call(HttpMethod.PUT, term + "/schedule",
				Map.of("periods", List.of(Map.of("startsAt", "09:00", "endsAt", "09:45"),
						Map.of("startsAt", "10:00", "endsAt", "10:45")), "grades",
						List.of(Map.of("grade", 1, "periodsByDay", List.of(2, 2, 2, 2, 2)),
								Map.of("grade", 2, "periodsByDay", List.of(2, 2, 2, 2, 2)))));
		String first = create(term + "/classes", Map.of("grade", 1, "number", 1));
		String second = create(term + "/classes", Map.of("grade", 2, "number", 1));
		if (lee == null) {
			lee = teacher("이서연");
			park = teacher("박지훈");
			kim = teacher("김민수");
			choi = teacher("최유진");
			korean = create("/subjects", Map.of("name", "국어", "shortName", "국"));
			create("/subjects", Map.of("name", "수학", "shortName", "수"));
		}
		lesson(first, korean, lee, 1);
		lesson(second, korean, park, 1);
		Response conditions = call(HttpMethod.PUT, term + "/teacher-conditions/" + choi,
				Map.of("unavailable", List.of(Map.of("day", 1, "period", 1))));
		assertThat(conditions.status()).as(conditions.body().toString()).isLessThan(300);
		timetable = api.generate(school, term);
		assertThat(publish(timetable, startsOn, false).status()).isEqualTo(200);
	}

	@Test
	void theSubstituteTeachesOnlyOnThatDay() {
		Response assigned = assign(lee, kim, "출장");
		assertThat(assigned.status()).as(assigned.body().toString()).isEqualTo(201);
		assertThat(assigned.body().path("lesson").asString()).isEqualTo("국어");
		assertThat(assigned.body().path("classes").toString()).isEqualTo("[\"1-1\"]");

		JsonNode section = student(MONDAY).path("lessons").get(0).path("sections").get(0);
		assertThat(section.path("teachers").toString()).isEqualTo("[\"김*수\"]");
		assertThat(section.path("originalTeachers").toString()).as("바뀌기 전 이름도 가린다").isEqualTo("[\"이*연\"]");
		JsonNode nextWeek = student(MONDAY.plusWeeks(1)).path("lessons").get(0).path("sections").get(0);
		assertThat(nextWeek.path("teachers").toString()).isEqualTo("[\"이*연\"]");
		assertThat(nextWeek.path("originalTeachers").isNull()).isTrue();

		assertThat(teacherDay(kim).path("lessons").size()).isEqualTo(1);
		JsonNode absent = teacherDay(lee);
		assertThat(absent.path("lessons").size()).isZero();
		assertThat(absent.path("removed").get(0).path("sections").get(0).path("teachers").toString())
			.isEqualTo("[\"김민수\"]");
	}

	@Test
	void rejectsTeachersWhoCannotTeachThen() {
		assertThat(code(assign(lee, park, null))).as("같은 시간에 수업이 있다").isEqualTo("TEACHER_BUSY");
		assertThat(code(assign(lee, choi, null))).as("수업할 수 없는 시간이다").isEqualTo("TEACHER_UNAVAILABLE");
		assertThat(assign(kim, choi, null).status()).as("담당 교사가 아니다").isEqualTo(400);
		assertThat(assign(lee, kim, null).status()).isEqualTo(201);
		assertThat(code(assign(lee, kim, null))).as("이미 배정한 수업").isEqualTo("TEACHER_BUSY");
		assertThat(code(assign(blockOf(park), park, kim, MONDAY))).as("다른 대강을 맡은 교사").isEqualTo("TEACHER_BUSY");
		assertThat(assign(blockOf(lee), lee, kim, MONDAY.plusDays(1)).status()).as("그 날 없는 수업").isEqualTo(404);
	}

	@Test
	void canBeChangedAndCancelled() {
		String jung = teacher("정하은");
		String kimToken = login(kim, "kim.ms");
		String jungToken = login(jung, "jung.he");
		String id = assign(lee, kim, "출장").text("id");
		call(HttpMethod.PUT, "/substitutions/" + id, Map.of("substituteId", kim, "reason", "병가"));
		assertThat(api.newsKinds(kimToken)).as("사유만 고치면 알리지 않는다")
			.containsExactly("SUBSTITUTION_ASSIGNED", "TIMETABLE_PUBLISHED");
		Response changed = call(HttpMethod.PUT, "/substitutions/" + id, Map.of("substituteId", jung, "reason", " "));
		assertThat(changed.body().path("substitute").path("name").asString()).isEqualTo("정하은");
		assertThat(changed.body().path("reason").isNull()).isTrue();
		JsonNode news = api.get("/teacher/news", kimToken).body().get(0);
		assertThat(news.path("kind").asString()).as("바뀌기 전의 대강 교사").isEqualTo("SUBSTITUTION_CHANGED");
		assertThat(news.path("detail").path("former").path("name").asString()).isEqualTo("김민수");
		assertThat(news.path("detail").path("substitute").path("id").asString()).isEqualTo(jung);
		assertThat(news.path("detail").path("lesson").path("teacher").path("name").asString()).isEqualTo("이서연");
		assertThat(news.toString()).doesNotContain("병가");
		assertThat(call(HttpMethod.PUT, "/substitutions/" + id, Map.of("substituteId", lee)).status()).isEqualTo(400);

		// 빠진 이서연이 같은 시간의 다른 수업을 맡으면 원래 수업으로 돌아올 수 없다.
		String other = assign(blockOf(park), park, lee, MONDAY).text("id");
		assertThat(code(call(HttpMethod.DELETE, "/substitutions/" + id, null))).isEqualTo("TEACHER_BUSY");
		assertThat(call(HttpMethod.DELETE, "/substitutions/" + other, null).status()).isEqualTo(204);
		assertThat(call(HttpMethod.DELETE, "/substitutions/" + id, null).status()).isEqualTo(204);
		assertThat(teacherDay(lee).path("lessons").size()).isEqualTo(1);
		assertThat(api.newsKinds(jungToken).getFirst()).isEqualTo("SUBSTITUTION_CANCELLED");
	}

	@Test
	void publishingAnotherTimetableNeedsConsentToCancelSubstitutions() {
		assign(lee, kim, "출장");
		assign(blockOf(lee), lee, kim, MONDAY.plusWeeks(2));
		String next = create("/timetables/" + timetable + "/copy", Map.of("name", "다음"));

		LocalDate from = MONDAY.plusWeeks(1);
		Response refused = publish(next, from, false);
		assertThat(code(refused)).isEqualTo("CHANGES_WILL_BE_CANCELLED");
		assertThat(refused.body().path("issues").size()).as("적용일 뒤의 대강만").isEqualTo(1);
		assertThat(refused.body().path("issues").get(0).path("substitution").path("date").asString())
			.isEqualTo(MONDAY.plusWeeks(2).toString());
		assertThat(call(HttpMethod.GET, "/timetables/" + next, null).body().path("timetable").path("effectiveFrom").isNull())
			.as("공개되지 않았다")
			.isTrue();

		assertThat(publish(next, from, true).status()).isEqualTo(200);
		assertThat(substitutions().size()).isEqualTo(1);

		// 새 시간표의 공개를 취소할 때도 같다.
		String block = blockOf(lee, next);
		assertThat(assign(block, lee, kim, MONDAY.plusWeeks(2)).status()).isEqualTo(201);
		String unpublish = "/timetables/" + next + "/publication";
		assertThat(code(call(HttpMethod.DELETE, unpublish, null))).isEqualTo("CHANGES_WILL_BE_CANCELLED");
		assertThat(call(HttpMethod.DELETE, unpublish + "?cancelChanges=true", null).status()).isEqualTo(200);
		assertThat(substitutions().size()).isEqualTo(1);
	}

	@Test
	void lessonsThatStartedCannotBeChanged() {
		LocalDate lastMonday = LocalDate.now().with(TemporalAdjusters.previous(DayOfWeek.MONDAY));
		openTerm(lastMonday.getYear(), lastMonday.minusWeeks(1));

		assertThat(code(assign(blockOf(lee), lee, kim, lastMonday))).isEqualTo("LESSON_STARTED");
	}

	@Test
	void onlyRelatedTeachersSeeTheReason() {
		String id = assign(lee, kim, "병가").text("id");
		String range = "?from=" + MONDAY + "&to=" + MONDAY;

		assertThat(api.get("/teacher/substitutions" + range, login(kim, "kim.ms")).body().get(0).path("reason").asString())
			.isEqualTo("병가");
		assertThat(api.get("/teacher/substitutions" + range, login(lee, "lee.sy")).body().size()).isEqualTo(1);
		String unrelated = login(park, "park.jh");
		assertThat(api.get("/teacher/substitutions" + range, unrelated).body().size()).isZero();
		assertThat(api.get("/teacher/timetable?grade=1&number=1&date=" + MONDAY, unrelated).body().toString())
			.contains("김민수")
			.doesNotContain("병가");
		assertThat(api.get("/admin/substitutions" + range, unrelated).status()).isEqualTo(403);
		assertThat(api.call(HttpMethod.DELETE, "/admin/substitutions/" + id, api.newSchool().adminToken(), null).status())
			.as("다른 학교의 관리자")
			.isEqualTo(404);
	}

	private Response assign(String teacher, String substitute, String reason) {
		Map<String, Object> body = new HashMap<>(Map.of("blockId", blockOf(teacher.equals(kim) ? lee : teacher), "date",
				MONDAY.toString(), "teacherId", teacher, "substituteId", substitute));
		body.put("reason", reason);
		return call(HttpMethod.POST, "/substitutions", body);
	}

	private Response assign(String block, String teacher, String substitute, LocalDate date) {
		return call(HttpMethod.POST, "/substitutions",
				Map.of("blockId", block, "date", date.toString(), "teacherId", teacher, "substituteId", substitute));
	}

	private JsonNode substitutions() {
		return call(HttpMethod.GET, "/substitutions?from=2090-03-01&to=2090-07-31", null).body();
	}

	private JsonNode student(LocalDate monday) {
		return api.student("/timetable?grade=1&number=1&date=" + monday, school.code(), "10.1.0.1", null)
			.body()
			.path("days")
			.get(0);
	}

	private JsonNode teacherDay(String teacher) {
		return api.get("/teacher/timetable?teacherId=" + teacher + "&date=" + MONDAY, school.adminToken())
			.body()
			.path("days")
			.get(0);
	}

	private String blockOf(String teacher) {
		return blockOf(teacher, timetable);
	}

	private String blockOf(String teacher, String id) {
		return call(HttpMethod.GET, "/timetables/" + id, null).body()
			.path("lessons")
			.valueStream()
			.filter(lesson -> lesson.path("sections").get(0).path("teacherIds").get(0).asString().equals(teacher))
			.findFirst()
			.orElseThrow()
			.path("blocks")
			.get(0)
			.path("id")
			.asString();
	}

	private String login(String teacher, String loginId) {
		Response issued = api.post("/admin/accounts", school.adminToken(), Map.of("teacherId", teacher, "loginId", loginId));
		return api.activate(school.code(), loginId, issued.text("temporaryPassword")).text("accessToken");
	}

	private String teacher(String name) {
		return create("/teachers", Map.of("name", name, "active", true, "subjectIds", List.of()));
	}

	private void lesson(String schoolClass, String subject, String teacher, int day) {
		create(term + "/lessons", Map.of("classIds", List.of(schoolClass), "blocks", List.of(1), "sections",
				List.of(Map.of("subjectId", subject, "teacherIds", List.of(teacher))), "fixedSlots",
				List.of(Map.of("block", 0, "day", day, "period", 1))));
	}

	private Response publish(String id, LocalDate from, boolean cancelChanges) {
		return call(HttpMethod.POST, "/timetables/" + id + "/publication",
				Map.of("effectiveFrom", from.toString(), "cancelChanges", cancelChanges));
	}

	private static String code(Response response) {
		return response.body().path("code").asString();
	}

	private String create(String path, Map<String, ?> body) {
		Response response = call(HttpMethod.POST, path, body);
		assertThat(response.status()).as(response.body().toString()).isEqualTo(201);
		return response.text("id");
	}

	private Response call(HttpMethod method, String path, Map<String, ?> body) {
		return api.call(method, "/admin" + path, school.adminToken(), body);
	}

}
