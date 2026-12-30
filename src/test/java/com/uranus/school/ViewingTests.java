package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.StudentResponse;
import com.uranus.school.ApiClient.TestSchool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

/** 두 학급이 있는 학교에서 시간표를 공개하고 학생과 교사로 조회한다. 모든 수업의 자리를 정해 결과가 늘 같다. */
@IntegrationTest
class ViewingTests {

	/** 2090년 3월 6일은 월요일이고, 학기는 그 전 목요일에 시작한다. */
	private static final String TERM_START = "2090-03-02";

	private static final String MONDAY = "2090-03-06";

	private static int addresses;

	@Autowired
	private ApiClient api;

	private TestSchool school;

	/** 테스트끼리 틀린 횟수를 나눠 쓰지 않게 한다. */
	private final String address = "10.0.0." + ++addresses;

	private String term;

	private String korean;

	private String lee;

	private String lab;

	private String timetable;

	@BeforeEach
	void publishTimetable() {
		school = api.newSchool();
		term = "/terms/" + create("/terms",
				Map.of("schoolYear", 2090, "semester", 1, "startsOn", TERM_START, "endsOn", "2090-07-20"));
		call(HttpMethod.PUT, term + "/schedule",
				Map.of("periods", List.of(period("09:00", "09:45"), period("10:00", "10:45"), period("11:00", "11:45")),
						"grades",
						List.of(Map.of("grade", 1, "periodsByDay", List.of(3, 2, 2, 2, 2)),
								Map.of("grade", 2, "periodsByDay", List.of(2, 2, 2, 2, 3)))));
		String home = create("/rooms", Map.of("name", "1-1 교실", "type", "일반 교실"));
		lab = create("/rooms", Map.of("name", "과학실", "type", "특별실"));
		String first = create(term + "/classes", Map.of("grade", 1, "number", 1, "homeRoomId", home));
		String second = create(term + "/classes", Map.of("grade", 2, "number", 1));
		korean = create("/subjects", Map.of("name", "국어", "shortName", "국"));
		String science = create("/subjects", Map.of("name", "과학", "shortName", "과"));
		lee = create("/teachers", Map.of("name", "이서연", "label", "국어", "active", true, "subjectIds", List.of()));
		String kim = create("/teachers", Map.of("name", "김민수", "active", true, "subjectIds", List.of()));

		create(term + "/lessons", Map.of("classIds", List.of(first), "blocks", List.of(2), "sections",
				List.of(section(korean, null, lee)), "fixedSlots", List.of(fixed(1, 2))));
		create(term + "/lessons",
				Map.of("name", "선택 A", "classIds", List.of(first, second), "blocks", List.of(1), "sections",
						List.of(section(korean, null, lee), section(science, lab, kim)), "fixedSlots",
						List.of(fixed(3, 1))));
		create(term + "/lessons", Map.of("classIds", List.of(first), "blocks", List.of(1), "sections",
				List.of(section(science, lab, kim)), "fixedSlots", List.of()));
		timetable = generate();
		moveScience(timetable, 2);
		publish(timetable, TERM_START);
	}

	@Test
	void studentsSeeTheirClassForTheWholeWeek() {
		StudentResponse found = student("/school", school.code().toLowerCase());
		assertThat(found.status()).as("소문자로 입력해도 된다").isEqualTo(200);
		assertThat(found.body().path("classes").toString())
			.isEqualTo("[{\"grade\":1,\"number\":1},{\"grade\":2,\"number\":1}]");

		JsonNode days = week(1, "2090-03-09");
		assertThat(days.size()).isEqualTo(5);
		assertThat(days.get(0).path("date").asString()).as("고른 날이 속한 주의 월요일부터").isEqualTo(MONDAY);
		assertThat(days.get(0).path("periods").size()).isEqualTo(3);
		assertThat(days.get(1).path("periods").size()).as("요일마다 교시 수가 다르다").isEqualTo(2);
		assertThat(days.get(0).path("publishedAt").isNull()).isFalse();

		JsonNode lesson = days.get(0).path("lessons").get(0);
		assertThat(lesson.path("period").asInt()).isEqualTo(2);
		assertThat(lesson.path("length").asInt()).isEqualTo(2);
		JsonNode section = lesson.path("sections").get(0);
		assertThat(section.path("subject").asString()).isEqualTo("국어");
		assertThat(section.path("shortName").asString()).isEqualTo("국");
		assertThat(section.path("room").asString()).isEqualTo("1-1 교실");
	}

	@Test
	void studentsSeeEverySectionOfAMovingLesson() {
		JsonNode lesson = week(2, MONDAY).get(2).path("lessons").get(0);

		assertThat(lesson.path("name").asString()).isEqualTo("선택 A");
		assertThat(lesson.path("classes").toString()).isEqualTo("[\"1-1\",\"2-1\"]");
		assertThat(lesson.path("sections").valueStream().map(section -> section.path("subject").asString()))
			.containsExactly("국어", "과학");
	}

	@Test
	void teacherNamesFollowTheSchoolSetting() {
		assertThat(teacherNames()).as("기본은 일부 가림").isEqualTo("[\"이*연\"]");
		setVisibility("HIDDEN");
		assertThat(teacherNames()).isEqualTo("[]");
		assertThat(student("/timetable?grade=1&number=1&date=" + MONDAY, school.code()).body().toString())
			.as("숨긴 이름은 응답 어디에도 없다")
			.doesNotContain("이서연")
			.doesNotContain(lee);
		setVisibility("FULL");
		assertThat(teacherNames()).as("동명이인을 구분하는 말은 학생에게 보이지 않는다").isEqualTo("[\"이서연\"]");
	}

	@Test
	void showsTheTimetableThatAppliesOnEachDay() {
		// 화요일에 하던 과학을 수요일부터는 목요일에 한다.
		String next = create("/timetables/" + timetable + "/copy", Map.of("name", "다음"));
		moveScience(next, 4);
		publish(next, "2090-03-08");

		JsonNode days = week(1, MONDAY);

		JsonNode tuesday = days.get(1);
		JsonNode thursday = days.get(3);
		assertThat(tuesday.path("lessons").get(0).path("sections").get(0).path("subject").asString()).isEqualTo("과학");
		assertThat(thursday.path("lessons").get(0).path("lessonId")).as("새 시간표에서도 같은 수업의 값은 바뀌지 않는다")
			.isEqualTo(tuesday.path("lessons").get(0).path("lessonId"));
		assertThat(thursday.path("publishedAt")).isNotEqualTo(tuesday.path("publishedAt"));
		assertThat(week(1, "2090-03-13").get(1).path("lessons").size()).as("다음 주 화요일").isZero();
	}

	@Test
	void daysOutsideTheTermOrBeforePublicationAreEmpty() {
		JsonNode firstWeek = week(1, TERM_START);
		assertThat(firstWeek.get(2).path("inTerm").asBoolean()).as("학기가 시작하기 전날").isFalse();
		assertThat(firstWeek.get(3).path("publishedAt").isNull()).as("학기 첫날").isFalse();
		assertThat(week(1, "2090-08-01").valueStream().allMatch(day -> day.path("periods").isEmpty())).isTrue();

		call(HttpMethod.DELETE, "/timetables/" + timetable + "/publication", null);
		JsonNode unpublished = week(1, MONDAY).get(0);
		assertThat(unpublished.path("lessons").size()).as("초안은 보이지 않는다").isZero();
		assertThat(unpublished.path("inTerm").asBoolean()).as("학기 중이지만 공개 전").isTrue();
	}

	@Test
	void answersNotModifiedUntilSomethingChanges() {
		String path = "/timetable?grade=1&number=1&date=" + MONDAY;
		StudentResponse first = student(path, school.code());
		assertThat(first.cacheControl()).contains("private");

		StudentResponse again = api.student(path, school.code(), address, first.etag());
		assertThat(again.status()).isEqualTo(304);
		assertThat(again.body().isEmpty()).isTrue();

		call(HttpMethod.PUT, "/subjects/" + korean, Map.of("name", "국어Ⅰ", "shortName", "국"));
		assertThat(api.student(path, school.code(), address, first.etag()).status()).as("과목 이름만 바뀌어도 알 수 있다")
			.isEqualTo(200);
	}

	@Test
	void rejectsWrongCodesAndLimitsGuessing() {
		assertThat(student("/school", "WRONG234").body().path("code").asString()).isEqualTo("SCHOOL_CODE_NOT_FOUND");
		assertThat(student("/timetable?grade=3&number=9&date=" + MONDAY, school.code()).status()).isEqualTo(404);
		for (int i = 0; i < 10; i++) {
			student("/school", "WRONG23" + i);
		}
		assertThat(student("/school", "WRONG234").status()).isEqualTo(429);
		assertThat(student("/school", school.code()).status()).as("이미 쓰던 코드는 계속 쓸 수 있다").isEqualTo(200);

		String reissued = call(HttpMethod.POST, "/school/code", null).text("code");
		assertThat(student("/school", school.code()).status()).as("바꾸기 전의 코드").isEqualTo(404);
		assertThat(api.student("/school", reissued, "10.9.0.1", null).status()).isEqualTo(200);
	}

	@Test
	void teachersSeeTheirOwnAndOthersTimetables() {
		Response issued = api.post("/admin/accounts", school.adminToken(), Map.of("teacherId", lee, "loginId", "lee.sy"));
		String token = api.activate(school.code(), "lee.sy", issued.text("temporaryPassword")).text("accessToken");

		Response directory = api.get("/teacher/directory", token);
		assertThat(directory.text("teacherId")).isEqualTo(lee);
		assertThat(directory.body().path("teachers").toString()).contains("이서연(국어)", "김민수");

		JsonNode own = api.get("/teacher/timetable?date=" + MONDAY, token).body().path("days");
		assertThat(own.get(0).path("lessons").get(0).path("classes").toString()).isEqualTo("[\"1-1\"]");
		assertThat(own.get(2).path("lessons").get(0).path("sections").size()).as("이동수업은 맡은 분반만").isEqualTo(1);
		assertThat(own.get(4).path("periods").size()).as("가장 늦게 끝나는 학년에 맞춘다").isEqualTo(3);

		JsonNode room = api.get("/teacher/timetable?roomId=" + lab + "&date=" + MONDAY, token).body().path("days");
		assertThat(room.get(2).path("lessons").get(0).path("sections").get(0).path("teachers").toString())
			.as("교사에게는 이름을 가리지 않는다")
			.isEqualTo("[\"김민수\"]");
		assertThat(api.get("/teacher/timetable?grade=2&number=1&date=" + MONDAY, token).status()).isEqualTo(200);
		assertThat(api.get("/teacher/timetable?grade=2&date=" + MONDAY, token).status()).isEqualTo(400);
		assertThat(api.get("/teacher/timetable?date=" + MONDAY, school.adminToken()).status())
			.as("수업을 맡지 않은 관리자는 본인 시간표가 없다")
			.isEqualTo(404);
		assertThat(api.get("/teacher/directory", null).status()).isEqualTo(401);
		TestSchool other = api.newSchool();
		assertThat(api.get("/teacher/timetable?teacherId=" + lee, other.adminToken()).body().toString())
			.as("다른 학교의 교사는 볼 수 없다")
			.doesNotContain("국어");
	}

	private String teacherNames() {
		return week(1, MONDAY).get(0).path("lessons").get(0).path("sections").get(0).path("teachers").toString();
	}

	private void setVisibility(String visibility) {
		call(HttpMethod.PUT, "/settings", Map.of("teacherNameVisibility", visibility, "swapApproval", "PEER_AND_ADMIN",
				"maxDailyLessons", 5, "maxConsecutiveLessons", 3));
	}

	private JsonNode week(int grade, String date) {
		StudentResponse response = student("/timetable?grade=" + grade + "&number=1&date=" + date, school.code());
		assertThat(response.status()).as(response.body().toString()).isEqualTo(200);
		return response.body().path("days");
	}

	private StudentResponse student(String path, String code) {
		return api.student(path, code, address, null);
	}

	/** 시간을 정하지 않은 과학을 1교시에 놓는다. */
	private void moveScience(String id, int day) {
		JsonNode block = get("/timetables/" + id).path("lessons")
			.valueStream()
			.flatMap(lesson -> lesson.path("blocks").valueStream())
			.filter(item -> !item.path("fixed").asBoolean())
			.findFirst()
			.orElseThrow();
		Response moved = call(HttpMethod.PUT, "/timetables/" + id + "/blocks", Map.of("moves", List.of(Map.of("blockId",
				block.path("id").asString(), "slot", Map.of("day", day, "period", 1), "pinned", false))));
		assertThat(moved.body().path("violations").size()).as(moved.body().toString()).isZero();
	}

	private String generate() {
		Response response = call(HttpMethod.POST, term + "/timetables", Map.of("name", "초안", "minutes", 1));
		assertThat(response.status()).as(response.body().toString()).isEqualTo(202);
		String id = response.text("id");
		call(HttpMethod.POST, "/timetables/" + id + "/stop", null);
		for (int i = 0; i < 300; i++) {
			String status = get("/timetables/" + id).path("timetable").path("status").asString();
			if (status.equals("DONE")) {
				return id;
			}
			if (status.equals("CANCELLED")) {
				return generate();
			}
			try {
				Thread.sleep(100);
			}
			catch (InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
		}
		throw new AssertionError("자동 편성이 끝나지 않았습니다.");
	}

	private void publish(String id, String date) {
		Response response = call(HttpMethod.POST, "/timetables/" + id + "/publication", Map.of("effectiveFrom", date));
		assertThat(response.status()).as(response.body().toString()).isEqualTo(200);
	}

	private static Map<String, String> period(String startsAt, String endsAt) {
		return Map.of("startsAt", startsAt, "endsAt", endsAt);
	}

	private static Map<String, Object> section(String subject, String room, String teacher) {
		Map<String, Object> section = new HashMap<>(Map.of("subjectId", subject, "teacherIds", List.of(teacher)));
		section.put("roomId", room);
		return section;
	}

	private static Map<String, Integer> fixed(int day, int period) {
		return Map.of("block", 0, "day", day, "period", period);
	}

	private String create(String path, Map<String, ?> body) {
		Response response = call(HttpMethod.POST, path, body);
		assertThat(response.status()).as(response.body().toString()).isEqualTo(201);
		return response.text("id");
	}

	private JsonNode get(String path) {
		return call(HttpMethod.GET, path, null).body();
	}

	private Response call(HttpMethod method, String path, Map<String, ?> body) {
		return api.call(method, "/admin" + path, school.adminToken(), body);
	}

}
