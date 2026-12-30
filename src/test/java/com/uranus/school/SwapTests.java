package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;
import com.uranus.school.database.DatabaseScope;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 모든 수업이 1교시이다. 1-1은 월 이서연, 화 김민수, 수 박지훈, 목 최유진, 금 이동수업이고, 2-1은 월 최유진, 수 이서연이다.
 * 그래서 이서연은 김민수와만 교체할 수 있다. 교체는 4주 안에서만 되므로 다음 주를 쓴다.
 */
@IntegrationTest
class SwapTests {

	private static final LocalDate MONDAY = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));

	private static final LocalDate TUESDAY = MONDAY.plusDays(1);

	private static final String PUBLISHED = "TIMETABLE_PUBLISHED";

	@Autowired
	private ApiClient api;

	@Autowired
	private DatabaseScope scope;

	@Autowired
	private JdbcClient jdbc;

	private TestSchool school;

	private String term;

	private String timetable;

	private String lee;

	private String kim;

	private String park;

	private String choi;

	private String leeToken;

	private String kimToken;

	private String leeMonday;

	private String kimTuesday;

	@BeforeEach
	void publishTimetable() {
		school = api.newSchool();
		term = "/terms/" + create("/terms",
				Map.of("schoolYear", MONDAY.getYear(), "semester", 1, "startsOn", MONDAY.minusWeeks(3).toString(),
						"endsOn", MONDAY.plusMonths(4).toString()));
		List<Integer> periods = List.of(2, 2, 2, 2, 2);
		admin(HttpMethod.PUT, term + "/schedule",
				Map.of("periods",
						List.of(Map.of("startsAt", "09:00", "endsAt", "09:45"),
								Map.of("startsAt", "10:00", "endsAt", "10:45")),
						"grades", List.of(Map.of("grade", 1, "periodsByDay", periods),
								Map.of("grade", 2, "periodsByDay", periods))));
		String first = create(term + "/classes", Map.of("grade", 1, "number", 1));
		String second = create(term + "/classes", Map.of("grade", 2, "number", 1));
		lee = teacher("이서연");
		kim = teacher("김민수");
		park = teacher("박지훈");
		choi = teacher("최유진");
		lesson(List.of(first), 1, lee);
		lesson(List.of(first), 2, kim);
		lesson(List.of(first), 3, park);
		lesson(List.of(first), 4, choi);
		lesson(List.of(second), 1, choi);
		lesson(List.of(second), 3, lee);
		lesson(List.of(first, second), 5, lee, kim);
		timetable = api.generate(school, term);
		assertThat(publish(timetable, MONDAY.minusWeeks(3), false).status()).isEqualTo(200);
		leeToken = login(lee, "lee.sy");
		kimToken = login(kim, "kim.ms");
		login(choi, "choi.yj");
		leeMonday = block(first, 1);
		kimTuesday = block(first, 2);
	}

	@Test
	void isAppliedAfterThePeerAndTheAdminAgree() {
		JsonNode options = api.get("/teacher/swaps/options?blockId=" + leeMonday + "&date=" + MONDAY, leeToken).body();
		assertThat(problems(options, "김민수")).containsOnly("");
		assertThat(problems(options, "박지훈")).as("계정이 없는 교사").containsOnly("PEER_WITHOUT_ACCOUNT");
		assertThat(problems(options, "최유진")).as("월요일 1교시에 2-1 수업이 있다").containsOnly("PEER_BUSY");
		assertThat(options.valueStream().map(item -> item.path("teacher").path("name").asString()))
			.doesNotContain("이서연");

		Response requested = request(MONDAY, TUESDAY);
		assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
		String id = requested.text("id");
		assertThat(requested.text("status")).isEqualTo("PEER_PENDING");
		assertThat(requested.body().path("requester").path("lesson").asString()).isEqualTo("1과목");
		Response again = request(MONDAY, TUESDAY.plusWeeks(1));
		assertThat(again.text("problem")).as("같은 수업의 다른 요청").isEqualTo("REQUEST_IN_PROGRESS");
		assertThat(day(MONDAY, 0).path("lessons").get(0).path("movedFrom").isNull()).as("아직 그대로").isTrue();

		assertThat(admin(HttpMethod.POST, "/swaps/" + id + "/approval", null).text("code")).isEqualTo("SWAP_CLOSED");
		assertThat(teacher(leeToken, id, "acceptance", null).status()).as("요청한 사람은 수락할 수 없다").isEqualTo(404);
		assertThat(teacher(kimToken, id, "acceptance", null).text("status")).isEqualTo("ADMIN_PENDING");
		assertThat(admin(HttpMethod.POST, "/swaps/" + id + "/approval", null).text("status")).isEqualTo("APPLIED");

		JsonNode monday = day(MONDAY, 0);
		JsonNode moved = monday.path("lessons").get(0);
		assertThat(moved.path("sections").get(0).path("subject").asString()).isEqualTo("2과목");
		assertThat(moved.path("movedFrom").path("date").asString()).isEqualTo(TUESDAY.toString());
		JsonNode gone = monday.path("removed").get(0);
		assertThat(gone.path("sections").get(0).path("subject").asString()).isEqualTo("1과목");
		assertThat(gone.path("movedTo").toString()).isEqualTo("{\"date\":\"" + TUESDAY + "\",\"period\":1}");
		assertThat(monday.toString()).doesNotContain("출장");
		assertThat(day(MONDAY.plusWeeks(1), 0).path("removed").size()).as("다음 주는 그대로").isZero();

		JsonNode own = api.get("/teacher/timetable?date=" + MONDAY, leeToken).body().path("days");
		assertThat(own.get(0).path("lessons").size()).isZero();
		assertThat(own.get(0).path("removed").size()).isEqualTo(1);
		assertThat(own.get(1).path("lessons").size()).isEqualTo(1);

		assertThat(api.newsKinds(kimToken)).as("상대 교사").containsExactly("SWAP_APPLIED", "SWAP_REQUESTED", PUBLISHED);
		assertThat(api.newsKinds(leeToken)).as("요청한 교사").containsExactly("SWAP_APPLIED", PUBLISHED);
		assertThat(api.newsKinds(school.adminToken())).as("스스로 한 일은 빼고 승인할 것만").containsExactly("SWAP_ACCEPTED");
		JsonNode news = studentNews(1);
		assertThat(news.get(0).path("kind").asString()).isEqualTo("SWAP_APPLIED");
		assertThat(news.get(0).path("detail").path("other").path("name").asString()).isEqualTo("2과목");
		assertThat(news.toString()).as("학생에게는 이름과 사유를 보내지 않는다")
			.doesNotContain("이서연")
			.doesNotContain("김민수")
			.doesNotContain("출장");
		assertThat(studentNews(2).size()).as("다른 반은 새 시간표만").isEqualTo(1);
	}

	@Test
	void canBeRefusedOrWithdrawnBeforeItIsApplied() {
		String refused = request(MONDAY, TUESDAY).text("id");
		Response rejected = teacher(kimToken, refused, "rejection", Map.of("note", "그날은 어려워요"));
		assertThat(rejected.text("status")).isEqualTo("REJECTED");
		assertThat(rejected.text("note")).isEqualTo("그날은 어려워요");
		assertThat(teacher(kimToken, refused, "acceptance", null).text("code")).isEqualTo("SWAP_CLOSED");
		assertThat(api.newsKinds(leeToken)).containsExactly("SWAP_REJECTED", PUBLISHED);

		String withdrawn = request(MONDAY, TUESDAY).text("id");
		assertThat(teacher(leeToken, withdrawn, "withdrawal", null).text("status")).isEqualTo("CANCELLED");

		String returned = request(MONDAY, TUESDAY).text("id");
		teacher(kimToken, returned, "acceptance", null);
		assertThat(admin(HttpMethod.POST, "/swaps/" + returned + "/return", Map.of()).text("status")).isEqualTo("RETURNED");
		assertThat(api.newsKinds(kimToken).getFirst()).as("반려는 상대 교사에게도 알린다").isEqualTo("SWAP_RETURNED");

		String expired = request(MONDAY, TUESDAY).text("id");
		scope.school(UUID.fromString(school.id()),
				() -> jdbc.sql("update swap set expires_at = now() where id = :id").param("id", UUID.fromString(expired)).update());
		assertThat(api.get("/teacher/swaps", kimToken).body().valueStream().map(item -> item.path("status").asString()))
			.containsExactly("EXPIRED", "RETURNED", "CANCELLED", "REJECTED");
		assertThat(teacher(kimToken, expired, "acceptance", null).text("code")).isEqualTo("SWAP_CLOSED");
		assertThat(request(MONDAY, TUESDAY).status()).as("끝난 요청은 새 요청을 막지 않는다").isEqualTo(201);
		assertThat(api.get("/admin/swaps", school.adminToken()).body().size()).isEqualTo(5);
		assertThat(api.get("/admin/swaps", kimToken).status()).isEqualTo(403);
	}

	@Test
	void rejectsLessonsThatCannotBeSwapped() {
		assertThat(request(MONDAY.minusWeeks(2), TUESDAY).text("code")).isEqualTo("LESSON_STARTED");
		assertThat(request(MONDAY, TUESDAY.plusWeeks(5)).text("code")).as("4주가 넘는다").isEqualTo("INVALID_REQUEST");
		assertThat(request(MONDAY, MONDAY).status()).as("그 날 없는 수업").isEqualTo(404);
		assertThat(request(kimToken, leeMonday, MONDAY, kimTuesday, TUESDAY).text("code")).as("남의 수업")
			.isEqualTo("INVALID_REQUEST");
		assertThat(request(leeToken, block(null, 5), MONDAY.plusDays(4), kimTuesday, TUESDAY).text("code")).as("이동수업")
			.isEqualTo("INVALID_REQUEST");
	}

	@Test
	void isNotAppliedWhenTheTimetableChangedMeanwhile() {
		approveByPeerOnly();
		String id = request(MONDAY, TUESDAY).text("id");
		assertThat(substitute(leeMonday, MONDAY, lee, park).status()).isEqualTo(201);

		Response accepted = teacher(kimToken, id, "acceptance", null);

		assertThat(accepted.text("status")).isEqualTo("CANCELLED");
		assertThat(accepted.text("note")).contains("그사이 시간표가 바뀌어");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("SWAP_FAILED");
		assertThat(day(MONDAY, 1).path("lessons").get(0).path("movedFrom").isNull()).isTrue();
	}

	@Test
	void theAdminCanUndoAnAppliedSwap() {
		approveByPeerOnly();
		LocalDate nextTuesday = TUESDAY.plusWeeks(1);
		String id = request(MONDAY, nextTuesday).text("id");
		assertThat(teacher(kimToken, id, "acceptance", null).text("status")).as("다른 주와도 교체한다").isEqualTo("APPLIED");
		assertThat(request(MONDAY, TUESDAY).text("problem")).as("옮긴 수업은 다시 교체하지 않는다").isEqualTo("ALREADY_CHANGED");

		// 옮긴 수업에도 보강을 배정할 수 있다.
		Response moved = substitute(leeMonday, MONDAY, lee, park);
		assertThat(moved.body().path("date").asString()).isEqualTo(nextTuesday.toString());
		assertThat(day(MONDAY.plusWeeks(1), 1).path("lessons").get(0).path("sections").get(0).path("teachers").toString())
			.isEqualTo("[\"박*훈\"]");
		assertThat(admin(HttpMethod.DELETE, "/substitutions/" + moved.text("id"), null).status()).isEqualTo(204);

		// 월요일에 비게 된 이서연이 다른 수업을 맡으면 되돌릴 수 없다.
		String other = substitute(block(null, 1), MONDAY, choi, lee).text("id");
		assertThat(admin(HttpMethod.POST, "/swaps/" + id + "/cancellation", Map.of()).text("problem"))
			.isEqualTo("REQUESTER_BUSY");
		admin(HttpMethod.DELETE, "/substitutions/" + other, null);
		assertThat(admin(HttpMethod.POST, "/swaps/" + id + "/cancellation", Map.of("note", "행사")).text("status"))
			.isEqualTo("CANCELLED");
		assertThat(day(MONDAY, 0).path("removed").size()).isZero();
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("SWAP_UNDONE");
		assertThat(api.newsKinds(school.adminToken())).as("상대 교사만 승인하는 학교에서는 반영한 것을 관리자에게 알린다")
			.containsExactly("SWAP_APPLIED");
	}

	@Test
	void publishingAnotherTimetableCancelsSwapsAfterConsent() {
		approveByPeerOnly();
		LocalDate nextTuesday = TUESDAY.plusWeeks(1);
		String id = request(MONDAY, nextTuesday).text("id");
		teacher(kimToken, id, "acceptance", null);
		substitute(leeMonday, MONDAY, lee, park);
		String next = create("/timetables/" + timetable + "/copy", Map.of("name", "다음"));

		Response refused = publish(next, MONDAY.plusWeeks(1), false);
		assertThat(refused.text("code")).isEqualTo("CHANGES_WILL_BE_CANCELLED");
		assertThat(refused.body().path("issues").valueStream().map(item -> item.path("swap").path("id").asString("")))
			.containsExactly("", id);
		assertThat(publish(next, MONDAY.plusWeeks(1), true).status()).isEqualTo(200);

		JsonNode swap = api.get("/teacher/swaps", leeToken).body().get(0);
		assertThat(swap.path("status").asString()).isEqualTo("CANCELLED");
		JsonNode monday = day(MONDAY, 0).path("lessons").get(0);
		assertThat(monday.path("movedFrom").isNull()).isTrue();
		assertThat(monday.path("sections").get(0).path("originalTeachers").isNull()).as("보강도 함께 취소된다").isTrue();
	}

	private JsonNode studentNews(int grade) {
		return api.student("/news?grade=" + grade + "&number=1", school.code(), "10.2.0.1", null).body();
	}

	private Response request(LocalDate date, LocalDate peerDate) {
		return request(leeToken, leeMonday, date, kimTuesday, peerDate);
	}

	private Response request(String token, String block, LocalDate date, String peerBlock, LocalDate peerDate) {
		return api.post("/teacher/swaps", token, Map.of("blockId", block, "date", date.toString(), "peerBlockId", peerBlock,
				"peerDate", peerDate.toString(), "reason", "출장"));
	}

	private Response teacher(String token, String id, String action, Map<String, ?> body) {
		return api.post("/teacher/swaps/" + id + "/" + action, token, body);
	}

	private Response substitute(String block, LocalDate date, String teacher, String substitute) {
		return admin(HttpMethod.POST, "/substitutions",
				Map.of("blockId", block, "date", date.toString(), "teacherId", teacher, "substituteId", substitute));
	}

	private void approveByPeerOnly() {
		Response saved = admin(HttpMethod.PUT, "/settings", Map.of("teacherNameVisibility", "MASKED", "swapApproval",
				"PEER_ONLY", "maxDailyLessons", 5, "maxConsecutiveLessons", 3));
		assertThat(saved.status()).isEqualTo(200);
	}

	private static List<String> problems(JsonNode options, String teacher) {
		return options.valueStream()
			.filter(item -> item.path("teacher").path("name").asString().equals(teacher))
			.map(item -> item.path("problem").asString(""))
			.toList();
	}

	/** 1-1의 하루. */
	private JsonNode day(LocalDate monday, int index) {
		return api.student("/timetable?grade=1&number=1&date=" + monday, school.code(), "10.2.0.1", null)
			.body()
			.path("days")
			.get(index);
	}

	/** 그 요일의 수업. schoolClass가 null이면 1-1만 듣는 수업이 아닌 것을 찾는다. */
	private String block(String schoolClass, int day) {
		return admin(HttpMethod.GET, "/timetables/" + timetable, null).body()
			.path("lessons")
			.valueStream()
			.filter(lesson -> lesson.path("blocks").get(0).path("day").asInt() == day)
			.filter(lesson -> lesson.path("classIds").toString().equals("[\"" + schoolClass + "\"]") == (schoolClass != null))
			.filter(lesson -> schoolClass != null || !lesson.path("blocks").get(0).path("id").asString().equals(leeMonday))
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

	/** 교사마다 분반 하나. 과목 이름으로 수업을 구분한다. */
	private void lesson(List<String> classes, int day, String... teachers) {
		List<Map<String, Object>> sections = new ArrayList<>();
		for (String teacher : teachers) {
			// 1-1만 듣는 수업을 먼저 만들므로 "1과목"은 1-1의 월요일 수업이다.
			Response subject = admin(HttpMethod.POST, "/subjects", Map.of("name", day + "과목", "shortName", "과"));
			if (subject.status() == 409) {
				subject = admin(HttpMethod.POST, "/subjects", Map.of("name", UUID.randomUUID().toString(), "shortName", "과"));
			}
			sections.add(Map.of("subjectId", subject.text("id"), "teacherIds", List.of(teacher)));
		}
		Map<String, Object> body = new HashMap<>(Map.of("classIds", classes, "blocks", List.of(1), "sections", sections,
				"fixedSlots", List.of(Map.of("block", 0, "day", day, "period", 1))));
		if (sections.size() > 1) {
			body.put("name", "선택 A");
		}
		create(term + "/lessons", body);
	}

	private Response publish(String id, LocalDate from, boolean cancelChanges) {
		return admin(HttpMethod.POST, "/timetables/" + id + "/publication",
				Map.of("effectiveFrom", from.toString(), "cancelChanges", cancelChanges));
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
