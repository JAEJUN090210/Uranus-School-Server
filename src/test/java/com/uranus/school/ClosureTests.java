package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class ClosureTests extends PublishedWeek {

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

}
