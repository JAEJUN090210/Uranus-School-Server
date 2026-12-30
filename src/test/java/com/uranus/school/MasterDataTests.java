package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

@IntegrationTest
class MasterDataTests {

	@Autowired
	private ApiClient api;

	private TestSchool school;

	private String term;

	@BeforeEach
	void createSchoolAndTerm() {
		school = api.newSchool();
		term = "/terms/" + create("/terms", term(2027, 1, "2027-03-02", "2027-07-20"));
		assertThat(put(term + "/schedule", schedule(7, List.of(7, 7, 6, 7, 7))).status()).isEqualTo(200);
	}

	@Test
	void storesMovingLessonWithSectionsAndFixedSlots() {
		String math = subject("수학");
		String english = subject("영어");
		String lab = room("과학실");
		String first = schoolClass(1, 1);
		String second = schoolClass(1, 2);
		String kim = teacher("김교사");
		String lee = teacher("이교사");
		String park = teacher("박교사");

		Response created = post(term + "/lessons", lesson("선택 A", List.of(second, first), List.of(2, 1),
				List.of(section(math, lab, kim, lee), section(english, null, park)),
				List.of(Map.of("block", 0, "day", 3, "period", 5))));

		assertThat(created.status()).isEqualTo(201);
		var lesson = get(term + "/lessons").body().get(0);
		assertThat(lesson).isEqualTo(created.body());
		assertThat(lesson.path("classIds").get(0).asString()).isEqualTo(first);
		assertThat(lesson.path("blocks").toString()).isEqualTo("[2,1]");
		assertThat(lesson.path("sections").get(0).path("teacherIds").size()).isEqualTo(2);
		assertThat(lesson.path("sections").get(1).path("roomId").isNull()).isTrue();
		assertThat(lesson.path("fixedSlots").get(0).path("period").asInt()).isEqualTo(5);
	}

	@Test
	void rejectsLessonsThatCannotBeScheduled() {
		String math = subject("수학");
		String room = room("과학실");
		String classId = schoolClass(1, 1);
		String kim = teacher("김교사");
		String lee = teacher("이교사");
		var single = List.of(section(math, null, kim));

		assertInvalid(lesson(null, List.of(classId), List.of(1),
				List.of(section(math, null, kim), section(math, null, kim)), List.of()));
		assertInvalid(lesson(null, List.of(classId), List.of(1),
				List.of(section(math, room, kim), section(math, room, lee)), List.of()));
		assertInvalid(lesson(null, List.of(classId, classId), List.of(1), single, List.of()));
		assertInvalid(lesson(null, List.of(classId), List.of(), single, List.of()));
		// 수요일은 6교시까지라 6교시에 시작하는 2시간 연속 수업은 넣을 수 없다.
		assertInvalid(lesson(null, List.of(classId), List.of(2), single,
				List.of(Map.of("block", 0, "day", 3, "period", 6))));
		assertInvalid(lesson(null, List.of(classId), List.of(2, 1), single,
				List.of(Map.of("block", 0, "day", 1, "period", 1), Map.of("block", 1, "day", 1, "period", 2))));
		assertInvalid(lesson(null, List.of(classId), List.of(1), single,
				List.of(Map.of("block", 1, "day", 1, "period", 1))));
		assertThat(get(term + "/lessons").body().size()).isZero();
	}

	@Test
	void updatingLessonReplacesEverything() {
		String math = subject("수학");
		String first = schoolClass(1, 1);
		String second = schoolClass(1, 2);
		String kim = teacher("김교사");
		String id = create(term + "/lessons", lesson("묶음", List.of(first, second), List.of(2),
				List.of(section(math, null, kim)), List.of(Map.of("block", 0, "day", 1, "period", 1))));

		put(term + "/lessons/" + id, lesson(null, List.of(second), List.of(1, 1, 1),
				List.of(section(math, null, kim)), List.of()));

		var lesson = get(term + "/lessons").body().get(0);
		assertThat(lesson.path("id").asString()).isEqualTo(id);
		assertThat(lesson.path("name").isNull()).isTrue();
		assertThat(lesson.path("classIds").size()).isEqualTo(1);
		assertThat(lesson.path("blocks").size()).isEqualTo(3);
		assertThat(lesson.path("fixedSlots").size()).isZero();
	}

	@Test
	void usedDataCannotBeDeletedAndUsagesAreReported() {
		String math = subject("수학");
		String home = room("1-1 교실");
		String classId = create(term + "/classes", Map.of("grade", 1, "number", 1, "homeRoomId", home));
		String kim = teacher("김교사");
		String lesson = create(term + "/lessons",
				lesson(null, List.of(classId), List.of(1), List.of(section(math, null, kim)), List.of()));

		Response subject = delete("/subjects/" + math);
		assertThat(subject.text("code")).isEqualTo("IN_USE");
		assertThat(subject.body().path("usages").get(0).asString()).isEqualTo("2027-1학기 1-1 수학");
		assertThat(delete("/rooms/" + home).body().path("usages").get(0).asString())
			.isEqualTo("2027-1학기 1-1 학급 교실");
		assertThat(delete("/teachers/" + kim).status()).isEqualTo(409);
		assertThat(delete(term + "/classes/" + classId).status()).isEqualTo(409);
		assertThat(delete(term).status()).isEqualTo(409);

		assertThat(delete(term + "/lessons/" + lesson).status()).isEqualTo(204);
		assertThat(delete("/subjects/" + math).status()).isEqualTo(204);
		assertThat(delete("/teachers/" + kim).status()).isEqualTo(204);
		assertThat(delete(term + "/classes/" + classId).status()).isEqualTo(204);
		assertThat(delete("/rooms/" + home).status()).isEqualTo(204);
		assertThat(delete(term).status()).isEqualTo(204);
		assertThat(delete(term).status()).isEqualTo(404);
	}

	@Test
	void copiesPreviousTermWithoutSharingClasses() {
		String math = subject("수학");
		String classId = schoolClass(1, 1);
		String kim = teacher("김교사");
		put(term + "/teacher-conditions/" + kim,
				Map.of("maxDailyLessons", 4, "unavailable", List.of(Map.of("day", 5, "period", 7))));
		create(term + "/lessons", lesson(null, List.of(classId), List.of(2, 1), List.of(section(math, null, kim)),
				List.of(Map.of("block", 1, "day", 2, "period", 3))));

		Map<String, Object> input = new HashMap<>(term(2027, 2, "2027-08-16", "2028-01-05"));
		input.put("copyFromTermId", term.substring("/terms/".length()));
		String copy = "/terms/" + create("/terms", input);

		assertThat(get(copy + "/schedule").body()).isEqualTo(get(term + "/schedule").body());
		assertThat(get(copy + "/teacher-conditions").body()).isEqualTo(get(term + "/teacher-conditions").body());
		String copiedClass = get(copy + "/classes").body().get(0).path("id").asString();
		assertThat(copiedClass).isNotEqualTo(classId);
		var lesson = get(copy + "/lessons").body().get(0);
		assertThat(lesson.path("classIds").get(0).asString()).isEqualTo(copiedClass);
		assertThat(lesson.path("blocks").toString()).isEqualTo("[2,1]");
		assertThat(lesson.path("fixedSlots").get(0).path("block").asInt()).isEqualTo(1);
	}

	@Test
	void teacherConditionsCanBeSetAndCleared() {
		String kim = teacher("김교사");
		String path = term + "/teacher-conditions/" + kim;

		put(path, Map.of("maxConsecutiveLessons", 2, "unavailable", List.of()));
		var condition = get(term + "/teacher-conditions").body().get(0);
		assertThat(condition.path("maxConsecutiveLessons").asInt()).isEqualTo(2);
		assertThat(condition.path("maxDailyLessons").isNull()).isTrue();

		put(path, Map.of("unavailable", List.of()));
		assertThat(get(term + "/teacher-conditions").body().size()).isZero();
	}

	@Test
	void rejectsInvalidTermsAndSchedules() {
		assertThat(post("/terms", term(2027, 2, "2027-07-20", "2027-12-31")).text("code")).isEqualTo("TERM_OVERLAP");
		assertThat(post("/terms", term(2027, 1, "2028-03-02", "2028-07-20")).text("code")).isEqualTo("DUPLICATE");
		assertThat(post("/terms", term(2028, 1, "2028-07-20", "2028-03-02")).status()).isEqualTo(400);
		assertThat(put(term + "/schedule", schedule(5, List.of(7, 7, 6, 7, 7))).status()).isEqualTo(400);
		assertThat(put(term + "/schedule", Map.of("grades", List.of(), "periods",
				List.of(period("09:00", "09:45"), period("09:40", "10:25"))))
			.status()).isEqualTo(400);
	}

	@Test
	void schoolsCannotReferenceEachOthersData() {
		String foreignSubject = subject("수학");
		String foreignTerm = term;
		String foreignTeacher = teacher("김교사");
		TestSchool first = school;
		school = api.newSchool();
		term = "/terms/" + create("/terms", term(2027, 1, "2027-03-02", "2027-07-20"));
		String classId = schoolClass(1, 1);
		String own = teacher("이교사");

		assertThat(get("/subjects").body().size()).isZero();
		assertThat(get(foreignTerm + "/lessons").status()).isEqualTo(404);
		assertThat(delete("/subjects/" + foreignSubject).status()).isEqualTo(404);
		assertThat(post(term + "/lessons", lesson(null, List.of(classId), List.of(1),
				List.of(section(foreignSubject, null, own)), List.of()))
			.text("code")).isEqualTo("REFERENCE_CONFLICT");
		assertThat(post(term + "/lessons", lesson(null, List.of(classId), List.of(1),
				List.of(section(subject("수학"), null, foreignTeacher)), List.of()))
			.text("code")).isEqualTo("REFERENCE_CONFLICT");
		String foreignAdmin = api.get("/auth/me", first.adminToken()).text("id");
		assertThat(put("/teachers/" + own + "/account", Map.of("accountId", foreignAdmin)).text("code"))
			.isEqualTo("REFERENCE_CONFLICT");
	}

	@Test
	void adminCanAlsoBeATeacherAndRenameUpdatesTheAccount() {
		String teacher = teacher("김교사");
		String admin = api.get("/auth/me", school.adminToken()).text("id");

		assertThat(put("/teachers/" + teacher + "/account", Map.of("accountId", admin)).text("accountId"))
			.isEqualTo(admin);
		assertThat(post("/accounts", Map.of("teacherId", teacher, "loginId", "another")).text("code"))
			.isEqualTo("ACCOUNT_ALREADY_LINKED");
		put("/teachers/" + teacher, Map.of("name", "새이름", "active", true, "subjectIds", List.of(subject("수학"))));

		assertThat(api.get("/auth/me", school.adminToken()).text("name")).isEqualTo("새이름");
		assertThat(delete("/teachers/" + teacher).body().path("usages").get(0).asString()).isEqualTo("로그인 계정 admin");
	}

	@Test
	void settingsHaveAgreedDefaultsAndCanBeChanged() {
		Response defaults = get("/settings");
		assertThat(defaults.text("teacherNameVisibility")).isEqualTo("MASKED");
		assertThat(defaults.text("swapApproval")).isEqualTo("PEER_AND_ADMIN");
		assertThat(defaults.body().path("maxDailyLessons").asInt()).isEqualTo(5);
		assertThat(defaults.body().path("maxConsecutiveLessons").asInt()).isEqualTo(3);

		put("/settings", Map.of("teacherNameVisibility", "HIDDEN", "swapApproval", "PEER_ONLY", "maxDailyLessons", 6,
				"maxConsecutiveLessons", 4));
		assertThat(get("/settings").text("swapApproval")).isEqualTo("PEER_ONLY");
	}

	private void assertInvalid(Map<String, ?> lesson) {
		assertThat(post(term + "/lessons", lesson).text("code")).isEqualTo("INVALID_REQUEST");
	}

	private String subject(String name) {
		return create("/subjects", Map.of("name", name, "shortName", name));
	}

	private String room(String name) {
		return create("/rooms", Map.of("name", name, "type", "일반 교실"));
	}

	private String teacher(String name) {
		return create("/teachers", Map.of("name", name, "active", true, "subjectIds", List.of()));
	}

	private String schoolClass(int grade, int number) {
		return create(term + "/classes", Map.of("grade", grade, "number", number));
	}

	private static Map<String, Object> term(int year, int semester, String startsOn, String endsOn) {
		return Map.of("schoolYear", year, "semester", semester, "startsOn", startsOn, "endsOn", endsOn);
	}

	private static Map<String, Object> schedule(int periods, List<Integer> firstGrade) {
		List<Map<String, String>> times = java.util.stream.IntStream.range(0, periods)
			.mapToObj(i -> period("%02d:00".formatted(9 + i), "%02d:45".formatted(9 + i)))
			.toList();
		return Map.of("periods", times, "grades", List.of(Map.of("grade", 1, "periodsByDay", firstGrade)));
	}

	private static Map<String, String> period(String startsAt, String endsAt) {
		return Map.of("startsAt", startsAt, "endsAt", endsAt);
	}

	private static Map<String, Object> lesson(String name, List<String> classIds, List<Integer> blocks,
			List<Map<String, Object>> sections, List<Map<String, Integer>> fixedSlots) {
		Map<String, Object> lesson = new HashMap<>(
				Map.of("classIds", classIds, "blocks", blocks, "sections", sections, "fixedSlots", fixedSlots));
		lesson.put("name", name);
		return lesson;
	}

	private static Map<String, Object> section(String subjectId, String roomId, String... teacherIds) {
		Map<String, Object> section = new HashMap<>(
				Map.of("subjectId", subjectId, "teacherIds", List.of(teacherIds)));
		section.put("roomId", roomId);
		return section;
	}

	private String create(String path, Map<String, ?> body) {
		Response response = post(path, body);
		assertThat(response.status()).as(response.body().toString()).isEqualTo(201);
		return response.text("id");
	}

	private Response get(String path) {
		return api.get("/admin" + path, school.adminToken());
	}

	private Response post(String path, Map<String, ?> body) {
		return api.post("/admin" + path, school.adminToken(), body);
	}

	private Response put(String path, Map<String, ?> body) {
		return api.call(HttpMethod.PUT, "/admin" + path, school.adminToken(), body);
	}

	private Response delete(String path) {
		return api.call(HttpMethod.DELETE, "/admin" + path, school.adminToken(), null);
	}

}
