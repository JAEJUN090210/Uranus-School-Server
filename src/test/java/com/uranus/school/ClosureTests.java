package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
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

/**
 * 1-1은 월요일 1교시 국어(이서연), 2~3교시 과학(김민수), 화요일 1교시 수학(박지훈)이고, 2-1은 월요일과 화요일 1교시 영어(최유진)이다.
 * 금요일 1교시에는 두 반이 이동수업(이서연, 김민수)을 듣는다. 교체는 4주 안에서만 되므로 다음 주를 쓴다.
 */
@IntegrationTest
class ClosureTests {

	private static final LocalDate MONDAY = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));

	private static final LocalDate TUESDAY = MONDAY.plusDays(1);

	private static final LocalDate FRIDAY = MONDAY.plusDays(4);

	private static final List<Map<String, Integer>> FIRST_GRADE = List.of(Map.of("grade", 1));

	@Autowired
	private ApiClient api;

	private TestSchool school;

	private String timetable;

	private String lee;

	private String kim;

	private String park;

	private String choi;

	private String leeToken;

	private String parkToken;

	@BeforeEach
	void publishTimetable() {
		school = api.newSchool();
		String term = "/terms/" + create("/terms",
				Map.of("schoolYear", MONDAY.getYear(), "semester", 1, "startsOn", MONDAY.minusWeeks(3).toString(),
						"endsOn", MONDAY.plusMonths(4).toString()));
		List<Integer> periods = List.of(3, 3, 3, 3, 3);
		admin(HttpMethod.PUT, term + "/schedule",
				Map.of("periods",
						List.of(Map.of("startsAt", "09:00", "endsAt", "09:45"),
								Map.of("startsAt", "10:00", "endsAt", "10:45"),
								Map.of("startsAt", "11:00", "endsAt", "11:45")),
						"grades", List.of(Map.of("grade", 1, "periodsByDay", periods),
								Map.of("grade", 2, "periodsByDay", periods))));
		String first = create(term + "/classes", Map.of("grade", 1, "number", 1));
		String second = create(term + "/classes", Map.of("grade", 2, "number", 1));
		lee = teacher("이서연");
		kim = teacher("김민수");
		park = teacher("박지훈");
		choi = teacher("최유진");
		lesson(term, List.of(first), List.of(1), List.of(List.of(1, 1)), Map.of("국어", lee));
		lesson(term, List.of(first), List.of(2), List.of(List.of(1, 2)), Map.of("과학", kim));
		lesson(term, List.of(first), List.of(1), List.of(List.of(2, 1)), Map.of("수학", park));
		lesson(term, List.of(second), List.of(1, 1), List.of(List.of(1, 1), List.of(2, 1)), Map.of("영어", choi));
		lesson(term, List.of(first, second), List.of(1), List.of(List.of(5, 1)), Map.of("문학", lee, "화학", kim));
		timetable = api.generate(school, term);
		assertThat(publish(timetable, MONDAY.minusWeeks(3)).status()).isEqualTo(200);
		leeToken = login(lee, "lee.sy");
		parkToken = login(park, "park.jh");
	}

	@Test
	void aHolidayHasNoLessonsAndStudentsAreNotToldWhy() {
		Response closed = close(MONDAY, null, null, List.of(), false);
		assertThat(closed.status()).as(closed.body().toString()).isEqualTo(201);
		assertThat(closed.body().path("firstPeriod").isNull()).isTrue();

		JsonNode monday = student(1, MONDAY);
		assertThat(monday.path("lessons").size()).isZero();
		assertThat(subjects(monday.path("removed"))).containsExactly("국어", "과학");
		assertThat(monday.path("removed").get(0).path("closure").toString()).isEqualTo("{\"reason\":null}");
		assertThat(monday.path("removed").get(1).path("length").asInt()).isEqualTo(2);
		assertThat(student(1, MONDAY.plusWeeks(1)).path("lessons").size()).as("다음 주는 그대로").isEqualTo(2);
		JsonNode own = teacher(lee, MONDAY);
		assertThat(own.path("lessons").size()).isZero();
		assertThat(own.path("removed").get(0).path("closure").path("reason").asString()).isEqualTo("체육대회");
		assertThat(substitute("국어", MONDAY, lee, park).status()).as("없앤 수업에는 대강을 배정하지 않는다").isEqualTo(404);

		JsonNode news = studentNews(2).get(0);
		assertThat(news.path("kind").asString()).isEqualTo("LESSONS_CLOSED");
		assertThat(news.path("detail").path("closure").path("date").asString()).isEqualTo(MONDAY.toString());
		assertThat(news.toString()).doesNotContain("체육대회");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("LESSONS_CLOSED");
		assertThat(api.newsKinds(parkToken)).as("그 날 수업이 없는 교사").doesNotContain("LESSONS_CLOSED");

		assertThat(api.get("/admin/closures", leeToken).status()).isEqualTo(403);
		assertThat(api.get("/admin/closures", school.adminToken()).body().size()).isEqualTo(1);
		assertThat(admin(HttpMethod.DELETE, "/closures/" + closed.text("id"), null).status()).isEqualTo(204);
		assertThat(subjects(student(1, MONDAY).path("lessons"))).containsExactly("국어", "과학");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("LESSONS_REOPENED");
	}

	@Test
	void onlyTheClosedPeriodsOfALongLessonAreRemoved() {
		assertThat(close(MONDAY, 3, 3, List.of(Map.of("grade", 1, "number", 1)), false).status()).isEqualTo(201);

		JsonNode monday = student(1, MONDAY);
		JsonNode science = monday.path("lessons").get(1);
		assertThat(science.path("period").asInt()).isEqualTo(2);
		assertThat(science.path("length").asInt()).isEqualTo(1);
		JsonNode gone = monday.path("removed").get(0);
		assertThat(gone.path("period").asInt()).isEqualTo(3);
		assertThat(gone.path("length").asInt()).isEqualTo(1);
		assertThat(student(2, MONDAY).path("removed").size()).as("다른 반").isZero();
	}

	@Test
	void aMovingLessonContinuesWhileAnyClassAttends() {
		String first = close(FRIDAY, 1, 1, FIRST_GRADE, false).text("id");
		assertThat(student(1, FRIDAY).path("lessons").size()).isZero();
		assertThat(student(2, FRIDAY).path("lessons").size()).isEqualTo(1);
		assertThat(teacher(lee, FRIDAY).path("lessons").size()).isEqualTo(1);

		close(FRIDAY, 1, 2, List.of(Map.of("grade", 2)), false);
		assertThat(teacher(lee, FRIDAY).path("lessons").size()).isZero();
		assertThat(teacher(lee, FRIDAY).path("removed").size()).as("이유가 같으면 한 번만").isEqualTo(1);

		admin(HttpMethod.DELETE, "/closures/" + first, null);
		assertThat(student(1, FRIDAY).path("lessons").size()).isEqualTo(1);
		assertThat(student(2, FRIDAY).path("lessons").size()).isZero();
	}

	@Test
	void changesInThatTimeAreCancelledAfterConsent() {
		assertThat(substitute("영어", MONDAY, choi, kim).status()).isEqualTo(201);
		String swap = swap();
		assertThat(subjects(student(1, TUESDAY).path("lessons"))).containsExactly("국어");

		Response refused = close(MONDAY, null, null, List.of(), false);
		assertThat(refused.text("code")).isEqualTo("CHANGES_WILL_BE_CANCELLED");
		assertThat(refused.body().path("issues").valueStream().map(item -> item.path("swap").path("id").asString("")))
			.containsExactly("", swap);
		assertThat(student(1, MONDAY).path("lessons").size()).as("아무것도 바꾸지 않았다").isEqualTo(2);

		assertThat(close(MONDAY, null, null, List.of(), true).status()).isEqualTo(201);
		assertThat(subjects(student(1, TUESDAY).path("lessons"))).as("교체가 풀렸다").containsExactly("수학");
		assertThat(subjects(student(1, MONDAY).path("removed"))).containsExactly("국어", "과학");
		JsonNode cancelled = api.get("/teacher/swaps", leeToken).body().get(0);
		assertThat(cancelled.path("status").asString()).isEqualTo("CANCELLED");
		assertThat(cancelled.path("note").asString()).contains("없어져");
		assertThat(admin(HttpMethod.GET, "/substitutions", null).body().size()).isZero();
		assertThat(api.newsKinds(parkToken)).startsWith("SWAP_UNDONE", "LESSONS_CLOSED");
	}

	@Test
	void requestsWaitingForAnAnswerAreCancelledToo() {
		request();
		assertThat(close(TUESDAY, 1, 1, FIRST_GRADE, true).status()).isEqualTo(201);
		assertThat(api.get("/teacher/swaps", leeToken).body().get(0).path("status").asString()).isEqualTo("CANCELLED");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("SWAP_FAILED");
	}

	@Test
	void lessonsDoNotReturnOnTopOfOtherLessons() {
		swap();
		// 월요일로 옮긴 박지훈이 화요일에 다른 수업을 맡았다.
		String other = substitute("영어", TUESDAY, choi, park).text("id");
		assertThat(close(MONDAY, 1, 1, FIRST_GRADE, true).text("code")).isEqualTo("RETURN_CLASH");
		assertThat(subjects(student(1, TUESDAY).path("lessons"))).as("아무것도 바꾸지 않았다").containsExactly("국어");
		admin(HttpMethod.DELETE, "/substitutions/" + other, null);

		String closure = close(MONDAY, 1, 1, FIRST_GRADE, true).text("id");
		String covered = substitute("영어", MONDAY, choi, lee).text("id");
		Response refused = admin(HttpMethod.DELETE, "/closures/" + closure, null);
		assertThat(refused.text("code")).as("수업이 없어진 이서연이 다른 수업을 맡았다").isEqualTo("RETURN_CLASH");
		assertThat(refused.text("detail")).contains("2-1");
		admin(HttpMethod.DELETE, "/substitutions/" + covered, null);
		assertThat(admin(HttpMethod.DELETE, "/closures/" + closure, null).status()).isEqualTo(204);
	}

	@Test
	void staysWhenAnotherTimetableIsPublished() {
		close(MONDAY, null, null, List.of(), false);
		String next = create("/timetables/" + timetable + "/copy", Map.of("name", "다음"));
		assertThat(publish(next, MONDAY).status()).isEqualTo(200);
		assertThat(student(1, MONDAY).path("lessons").size()).isZero();
	}

	@Test
	void rejectsTimesWithoutLessons() {
		assertThat(close(MONDAY.plusDays(5), null, null, List.of(), false).text("code")).as("토요일")
			.isEqualTo("INVALID_REQUEST");
		assertThat(close(MONDAY.plusYears(1).with(DayOfWeek.MONDAY), null, null, List.of(), false).text("code")).as("학기가 아닌 날")
			.isEqualTo("INVALID_REQUEST");
		assertThat(close(MONDAY, 3, 2, List.of(), false).status()).as("거꾸로 된 교시").isEqualTo(400);
		assertThat(close(MONDAY, 1, 4, List.of(), false).status()).as("없는 교시").isEqualTo(400);
		assertThat(close(MONDAY, 1, null, List.of(), false).status()).as("끝 교시 없음").isEqualTo(400);
		assertThat(close(MONDAY, null, null, List.of(Map.of("grade", 3)), false).status()).as("없는 학년").isEqualTo(400);
		assertThat(close(MONDAY.minusWeeks(2), null, null, List.of(), false).text("code")).isEqualTo("LESSON_STARTED");
		assertThat(admin(HttpMethod.POST, "/closures",
				Map.of("date", MONDAY.toString(), "wholeSchool", false, "targets", List.of(), "reason", "행사"))
			.status()).as("대상 없음").isEqualTo(400);
		assertThat(admin(HttpMethod.POST, "/closures",
				Map.of("date", MONDAY.toString(), "wholeSchool", true, "targets", List.of(), "reason", " "))
			.status()).as("이유 없음").isEqualTo(400);
	}

	/** targets가 비어 있으면 학교 전체이다. */
	private Response close(LocalDate date, Integer first, Integer last, List<Map<String, Integer>> targets,
			boolean cancelChanges) {
		Map<String, Object> body = new HashMap<>(Map.of("date", date.toString(), "wholeSchool", targets.isEmpty(),
				"targets", targets, "reason", "체육대회", "cancelChanges", cancelChanges));
		body.put("firstPeriod", first);
		body.put("lastPeriod", last);
		return admin(HttpMethod.POST, "/closures", body);
	}

	/** 월요일 국어와 화요일 수학의 교체를 요청한다. */
	private String request() {
		Response requested = api.post("/teacher/swaps", leeToken, Map.of("blockId", block("국어", 1), "date",
				MONDAY.toString(), "peerBlockId", block("수학", 2), "peerDate", TUESDAY.toString(), "reason", "출장"));
		assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
		return requested.text("id");
	}

	private String swap() {
		String id = request();
		api.post("/teacher/swaps/" + id + "/acceptance", parkToken, null);
		assertThat(admin(HttpMethod.POST, "/swaps/" + id + "/approval", null).text("status")).isEqualTo("APPLIED");
		return id;
	}

	private Response substitute(String subject, LocalDate date, String teacher, String substitute) {
		return admin(HttpMethod.POST, "/substitutions", Map.of("blockId", block(subject, date.getDayOfWeek().getValue()),
				"date", date.toString(), "teacherId", teacher, "substituteId", substitute));
	}

	private static List<String> subjects(JsonNode lessons) {
		return lessons.valueStream()
			.map(lesson -> lesson.path("sections").get(0).path("subject").asString())
			.toList();
	}

	private JsonNode student(int grade, LocalDate date) {
		return api.student("/timetable?grade=" + grade + "&number=1&date=" + date, school.code(), "10.3.0.1", null)
			.body()
			.path("days")
			.get(date.getDayOfWeek().getValue() - 1);
	}

	private JsonNode studentNews(int grade) {
		return api.student("/news?grade=" + grade + "&number=1", school.code(), "10.3.0.1", null).body();
	}

	private JsonNode teacher(String id, LocalDate date) {
		return api.get("/teacher/timetable?teacherId=" + id + "&date=" + date, school.adminToken())
			.body()
			.path("days")
			.get(date.getDayOfWeek().getValue() - 1);
	}

	/** 공개한 시간표에서 그 과목이 그 요일에 하는 수업. */
	private String block(String subject, int day) {
		String teacher = Map.of("국어", lee, "수학", park, "영어", choi).get(subject);
		return api.get("/teacher/timetable?teacherId=" + teacher + "&date=" + MONDAY.plusWeeks(2), school.adminToken())
			.body()
			.path("days")
			.get(day - 1)
			.path("lessons")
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

	/** slots는 블록마다 요일과 교시이다. */
	private void lesson(String term, List<String> classes, List<Integer> blocks, List<List<Integer>> slots,
			Map<String, String> teacherBySubject) {
		List<Map<String, Object>> sections = new ArrayList<>();
		teacherBySubject.forEach((subject, teacher) -> sections.add(Map.of("subjectId",
				create("/subjects", Map.of("name", subject, "shortName", subject)), "teacherIds", List.of(teacher))));
		List<Map<String, Integer>> fixed = new ArrayList<>();
		slots.forEach(slot -> fixed.add(Map.of("block", fixed.size(), "day", slot.get(0), "period", slot.get(1))));
		Map<String, Object> body = new HashMap<>(
				Map.of("classIds", classes, "blocks", blocks, "sections", sections, "fixedSlots", fixed));
		if (sections.size() > 1) {
			body.put("name", "선택 A");
		}
		create(term + "/lessons", body);
	}

	private Response publish(String id, LocalDate from) {
		return admin(HttpMethod.POST, "/timetables/" + id + "/publication",
				Map.of("effectiveFrom", from.toString(), "cancelChanges", false));
	}

	private String create(String path, Map<String, ?> body) {
		Response response = admin(HttpMethod.POST, path, body);
		assertThat(response.status()).as(response.body().toString()).isEqualTo(201);
		return response.text("id");
	}

	private Response admin(HttpMethod method, String path, Map<String, ?> body) {
		return api.call(method, "/admin" + path, school.adminToken(), body);
	}

}
