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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

/**
 * 날짜별 변경을 시험할 공개된 시간표.
 * 1-1은 월요일 1교시 국어(이서연), 2~3교시 과학(김민수), 화요일 1교시 수학(박지훈)이고, 2-1은 월요일과 화요일 1교시 영어(최유진)이다.
 * 금요일 1교시에는 두 반이 이동수업(이서연, 김민수)을 듣는다. 교체는 4주 안에서만 되므로 다음 주를 쓴다.
 */
@IntegrationTest
abstract class PublishedWeek {

	static final LocalDate MONDAY = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));

	static final LocalDate TUESDAY = MONDAY.plusDays(1);

	static final LocalDate FRIDAY = MONDAY.plusDays(4);

	static final List<Map<String, Integer>> FIRST_GRADE = List.of(Map.of("grade", 1));

	@Autowired
	ApiClient api;

	TestSchool school;

	String term;

	String firstClass;

	String timetable;

	String lee;

	String kim;

	String park;

	String choi;

	String leeToken;

	String parkToken;

	@BeforeEach
	void publishTimetable() {
		school = api.newSchool();
		term = "/terms/" + create("/terms",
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
		firstClass = create(term + "/classes", Map.of("grade", 1, "number", 1));
		String second = create(term + "/classes", Map.of("grade", 2, "number", 1));
		lee = teacher("이서연");
		kim = teacher("김민수");
		park = teacher("박지훈");
		choi = teacher("최유진");
		lesson(List.of(firstClass), List.of(1), List.of(List.of(1, 1)), Map.of("국어", lee));
		lesson(List.of(firstClass), List.of(2), List.of(List.of(1, 2)), Map.of("과학", kim));
		lesson(List.of(firstClass), List.of(1), List.of(List.of(2, 1)), Map.of("수학", park));
		lesson(List.of(second), List.of(1, 1), List.of(List.of(1, 1), List.of(2, 1)), Map.of("영어", choi));
		lesson(List.of(firstClass, second), List.of(1), List.of(List.of(5, 1)), Map.of("문학", lee, "화학", kim));
		timetable = api.generate(school, term);
		assertThat(publish(timetable, MONDAY.minusWeeks(3)).status()).isEqualTo(200);
		leeToken = login(lee, "lee.sy");
		parkToken = login(park, "park.jh");
	}

	/** targets가 비어 있으면 학교 전체이다. */
	Response close(LocalDate date, Integer first, Integer last, List<Map<String, Integer>> targets,
			boolean cancelChanges) {
		Map<String, Object> body = new HashMap<>(Map.of("date", date.toString(), "wholeSchool", targets.isEmpty(),
				"targets", targets, "reason", "체육대회", "cancelChanges", cancelChanges));
		body.put("firstPeriod", first);
		body.put("lastPeriod", last);
		return admin(HttpMethod.POST, "/closures", body);
	}

	/** 월요일 국어와 화요일 수학의 교체를 요청한다. */
	String request() {
		Response requested = api.post("/teacher/swaps", leeToken, Map.of("blockId", block("국어", 1), "date",
				MONDAY.toString(), "peerBlockId", block("수학", 2), "peerDate", TUESDAY.toString(), "reason", "출장"));
		assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
		return requested.text("id");
	}

	String swap() {
		String id = request();
		api.post("/teacher/swaps/" + id + "/acceptance", parkToken, null);
		assertThat(admin(HttpMethod.POST, "/swaps/" + id + "/approval", null).text("status")).isEqualTo("APPLIED");
		return id;
	}

	Response substitute(String subject, LocalDate date, String teacher, String substitute) {
		return admin(HttpMethod.POST, "/substitutions", Map.of("blockId", block(subject, date.getDayOfWeek().getValue()),
				"date", date.toString(), "teacherId", teacher, "substituteId", substitute));
	}

	static List<String> subjects(JsonNode lessons) {
		return lessons.valueStream()
			.map(lesson -> lesson.path("sections").get(0).path("subject").asString())
			.toList();
	}

	JsonNode student(int grade, LocalDate date) {
		return api.student("/timetable?grade=" + grade + "&number=1&date=" + date, school.code(), "10.3.0.1", null)
			.body()
			.path("days")
			.get(date.getDayOfWeek().getValue() - 1);
	}

	JsonNode studentNews(int grade) {
		return api.student("/news?grade=" + grade + "&number=1", school.code(), "10.3.0.1", null).body();
	}

	JsonNode teacher(String id, LocalDate date) {
		return api.get("/teacher/timetable?teacherId=" + id + "&date=" + date, school.adminToken())
			.body()
			.path("days")
			.get(date.getDayOfWeek().getValue() - 1);
	}

	/** 공개한 시간표에서 그 과목이 그 요일에 하는 수업. */
	String block(String subject, int day) {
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

	String subjectId(String name) {
		return admin(HttpMethod.GET, "/subjects", null).body()
			.valueStream()
			.filter(item -> item.path("name").asString().equals(name))
			.findFirst()
			.orElseThrow()
			.path("id")
			.asString();
	}

	String login(String teacher, String loginId) {
		Response issued = api.post("/admin/accounts", school.adminToken(), Map.of("teacherId", teacher, "loginId", loginId));
		return api.activate(school.code(), loginId, issued.text("temporaryPassword")).text("accessToken");
	}

	String teacher(String name) {
		return create("/teachers", Map.of("name", name, "active", true, "subjectIds", List.of()));
	}

	/** slots는 블록마다 요일과 교시이다. */
	void lesson(List<String> classes, List<Integer> blocks, List<List<Integer>> slots,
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

	Response publish(String id, LocalDate from) {
		return admin(HttpMethod.POST, "/timetables/" + id + "/publication",
				Map.of("effectiveFrom", from.toString(), "cancelChanges", false));
	}

	String create(String path, Map<String, ?> body) {
		Response response = admin(HttpMethod.POST, path, body);
		assertThat(response.status()).as(response.body().toString()).isEqualTo(201);
		return response.text("id");
	}

	Response admin(HttpMethod method, String path, Map<String, ?> body) {
		return api.call(method, "/admin" + path, school.adminToken(), body);
	}

}
