package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class MakeupTests extends PublishedWeek {

	@Test
	void addsALessonToAnEmptyTime() {
		Response added = add(TUESDAY, 2, 2, "1-1", "국어", lee, Map.of("reason", "학회 참석"));
		assertThat(added.status()).as(added.body().toString()).isEqualTo(201);
		assertThat(added.text("schoolClass")).isEqualTo("1-1");
		assertThat(added.text("lesson")).isEqualTo("국어");
		assertThat(added.body().path("room").isNull()).isTrue();

		JsonNode tuesday = student(1, TUESDAY);
		assertThat(subjects(tuesday.path("lessons"))).containsExactly("수학", "국어");
		JsonNode lesson = tuesday.path("lessons").get(1);
		assertThat(lesson.path("makeup").asBoolean()).isTrue();
		assertThat(lesson.path("length").asInt()).isEqualTo(2);
		assertThat(lesson.path("sections").get(0).path("teachers").toString()).as("학생에게는 이름을 가린다")
			.isEqualTo("[\"이*연\"]");
		assertThat(tuesday.toString()).doesNotContain("학회");
		assertThat(tuesday.path("lessons").get(0).path("makeup").asBoolean()).isFalse();
		assertThat(teacher(lee, TUESDAY).path("lessons").get(0).path("classes").toString()).isEqualTo("[\"1-1\"]");
		assertThat(student(1, TUESDAY.plusWeeks(1)).path("lessons").size()).as("다음 주는 그대로").isEqualTo(1);
		assertThat(student(2, TUESDAY).path("lessons").size()).as("다른 반").isEqualTo(1);

		JsonNode news = studentNews(1).get(0);
		assertThat(news.path("kind").asString()).isEqualTo("MAKEUP_ADDED");
		assertThat(news.toString()).doesNotContain("이서연").doesNotContain("학회");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("MAKEUP_ADDED");
		assertThat(api.get("/teacher/makeups", leeToken).body().get(0).path("reason").asString()).isEqualTo("학회 참석");
		assertThat(api.get("/teacher/makeups", parkToken).body().size()).isZero();
		assertThat(api.get("/admin/makeups", leeToken).status()).isEqualTo(403);

		assertThat(admin(HttpMethod.DELETE, "/makeups/" + added.text("id"), null).status()).isEqualTo(204);
		assertThat(student(1, TUESDAY).path("lessons").size()).isEqualTo(1);
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("MAKEUP_CANCELLED");
	}

	@Test
	void theClassTheTeacherAndTheRoomMustBeFree() {
		assertThat(add(TUESDAY, 1, 1, "1-1", "국어", lee, Map.of()).text("code")).isEqualTo("CLASS_BUSY");
		assertThat(add(MONDAY, 1, 1, "2-1", "국어", choi, Map.of()).text("code")).isEqualTo("CLASS_BUSY");
		assertThat(add(MONDAY, 2, 1, "2-1", "과학", kim, Map.of()).text("code")).isEqualTo("TEACHER_BUSY");
		assertThat(add(MONDAY, 3, 1, "2-1", "과학", kim, Map.of()).text("code")).as("이어서 하는 수업의 뒤 교시")
			.isEqualTo("TEACHER_BUSY");

		String room = create("/rooms", Map.of("name", "과학실", "type", "특별실"));
		assertThat(add(TUESDAY, 2, 1, "1-1", "국어", lee, Map.of("roomId", room)).body().path("room").asString())
			.isEqualTo("과학실");
		assertThat(add(TUESDAY, 2, 1, "2-1", "수학", park, Map.of("roomId", room)).text("code")).isEqualTo("ROOM_BUSY");
		assertThat(add(TUESDAY, 2, 1, "2-1", "국어", lee, Map.of()).text("code")).as("보강끼리도 겹치지 않는다")
			.isEqualTo("TEACHER_BUSY");
		assertThat(admin(HttpMethod.DELETE, "/rooms/" + room, null).text("code")).isEqualTo("IN_USE");
		assertThat(substitute("영어", TUESDAY, choi, lee).status()).as("다른 시간의 대강").isEqualTo(201);

		assertThat(add(MONDAY.plusDays(5), 1, 1, "1-1", "국어", lee, Map.of()).status()).as("토요일").isEqualTo(400);
		assertThat(add(TUESDAY, 3, 2, "1-1", "국어", lee, Map.of()).status()).as("없는 교시").isEqualTo(400);
		assertThat(add(TUESDAY.minusWeeks(2), 2, 1, "1-1", "국어", lee, Map.of()).text("code")).isEqualTo("LESSON_STARTED");
		assertThat(add(TUESDAY, 3, 1, "1-9", "국어", lee, Map.of()).status()).as("없는 반").isEqualTo(404);
	}

	@Test
	void teachersCannotTakeOtherLessonsAtThatTime() {
		add(TUESDAY, 1, 1, "2-1", "국어", lee, Map.of());
		assertThat(student(2, TUESDAY).path("lessons").size()).as("영어가 있어 넣지 못했다").isEqualTo(1);
		close(TUESDAY, 1, 1, List.of(Map.of("grade", 2)), false);
		assertThat(add(TUESDAY, 1, 1, "2-1", "국어", lee, Map.of()).status()).as("삭제한 시간에는 넣을 수 있다").isEqualTo(201);

		assertThat(subjects(student(2, TUESDAY).path("lessons"))).containsExactly("국어");
		assertThat(substitute("수학", TUESDAY, park, lee).text("code")).isEqualTo("TEACHER_BUSY");
		String url = "/teacher/swaps/options?blockId=" + block("국어", 1) + "&date=" + MONDAY;
		JsonNode options = api.get(url, leeToken).body();
		assertThat(options.valueStream().filter(item -> item.path("date").asString().equals(TUESDAY.toString()))
			.map(item -> item.path("problem").asString()))
			.as("보강은 교체할 수 없고, 보강하는 시간으로 옮길 수도 없다")
			.containsExactly("REQUESTER_BUSY");
	}

	@Test
	void closingThatTimeCancelsTheMakeupAfterConsent() {
		add(TUESDAY, 2, 1, "1-1", "국어", lee, Map.of());
		assertThat(close(TUESDAY, 2, 2, List.of(Map.of("grade", 2)), false).status()).as("다른 학년").isEqualTo(201);
		Response refused = close(TUESDAY, 2, 3, FIRST_GRADE, false);
		assertThat(refused.text("code")).isEqualTo("CHANGES_WILL_BE_CANCELLED");
		assertThat(refused.body().path("issues").get(0).path("makeup").path("lesson").asString()).isEqualTo("국어");
		assertThat(close(TUESDAY, 2, 3, FIRST_GRADE, true).status()).isEqualTo(201);
		assertThat(subjects(student(1, TUESDAY).path("lessons"))).containsExactly("수학");
		assertThat(api.newsKinds(leeToken).getFirst()).isEqualTo("LESSONS_CLOSED");
	}

	@Test
	void aClosedLessonDoesNotReturnOnTopOfAMakeup() {
		String closure = close(FRIDAY, 1, 1, FIRST_GRADE, false).text("id");
		assertThat(add(FRIDAY, 1, 1, "1-1", "수학", park, Map.of()).status()).as("다른 반만 듣는 이동수업 시간").isEqualTo(201);
		assertThat(admin(HttpMethod.DELETE, "/closures/" + closure, null).text("code")).isEqualTo("RETURN_CLASH");
		assertThat(subjects(student(1, FRIDAY).path("lessons"))).containsExactly("수학");
	}

	@Test
	void publishingAnotherTimetableCancelsOnlyClashingMakeups() {
		String clashing = add(TUESDAY, 2, 1, "1-1", "국어", lee, Map.of()).text("id");
		String kept = add(TUESDAY, 3, 1, "1-1", "국어", lee, Map.of()).text("id");
		lesson(List.of(firstClass), List.of(1), List.of(List.of(2, 2)), Map.of("음악", choi));
		String next = api.generate(school, term);

		Response refused = publish(next, MONDAY);
		assertThat(refused.text("code")).isEqualTo("CHANGES_WILL_BE_CANCELLED");
		assertThat(refused.body().path("issues").valueStream().map(item -> item.path("makeup").path("id").asString()))
			.containsExactly(clashing);
		Response published = admin(HttpMethod.POST, "/timetables/" + next + "/publication",
				Map.of("effectiveFrom", MONDAY.toString(), "cancelChanges", true));
		assertThat(published.status()).isEqualTo(200);
		assertThat(admin(HttpMethod.GET, "/makeups", null).body().valueStream().map(item -> item.path("id").asString()))
			.containsExactly(kept);
	}

	/** schoolClass는 "1-1"처럼 적는다. */
	private Response add(LocalDate date, int period, int length, String schoolClass, String subject, String teacher,
			Map<String, String> more) {
		String[] parts = schoolClass.split("-");
		Map<String, Object> body = new HashMap<>(Map.of("date", date.toString(), "period", period, "length", length, "grade",
				Integer.valueOf(parts[0]), "number", Integer.valueOf(parts[1]), "subjectId", subjectId(subject),
				"teacherId", teacher));
		body.putAll(more);
		return admin(HttpMethod.POST, "/makeups", body);
	}

	private String subjectId(String name) {
		return admin(HttpMethod.GET, "/subjects", null).body()
			.valueStream()
			.filter(item -> item.path("name").asString().equals(name))
			.findFirst()
			.orElseThrow()
			.path("id")
			.asString();
	}

}
