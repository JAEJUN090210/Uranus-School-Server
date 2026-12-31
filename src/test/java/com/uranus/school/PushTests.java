package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

class PushTests extends PublishedWeek {

	@Autowired
	FakeFirebase firebase;

	@Test
	void sendsWhatEachPersonMaySee() {
		String student = student(1, true, true);
		String otherGrade = student(2, true, true);
		String original = phone(leeToken);
		String substitute = phone(parkToken);
		String admin = phone(school.adminToken());
		assertThat(substitute("국어", MONDAY, lee, park).status()).isEqualTo(201);

		JsonNode toStudent = only(student);
		String time = "%d월 %d일 월 1교시".formatted(MONDAY.getMonthValue(), MONDAY.getDayOfMonth());
		assertThat(title(toStudent)).as("학생에게는 교체라고만 알린다").isEqualTo("수업이 교체됐어요");
		assertThat(body(toStudent)).isEqualTo(time + " 국어 수업이에요.");
		assertThat(toStudent.path("data").path("open").asString()).isEqualTo("WEEK");
		assertThat(toStudent.path("data").path("date").asString()).isEqualTo(MONDAY.toString());
		assertThat(toStudent.path("android").path("notification").path("channel_id").asString()).isEqualTo("timetable");

		assertThat(title(only(substitute))).isEqualTo("대강을 맡게 됐어요");
		assertThat(body(only(substitute))).isEqualTo(time + " 1-1 국어 수업을 대신 해요.");
		assertThat(title(only(original))).isEqualTo("대강이 배정됐어요");
		assertThat(List.of(only(substitute), only(original)).toString()).as("교사 이름은 적지 않는다")
			.doesNotContain("이서연")
			.doesNotContain("박지훈");

		assertThat(close(TUESDAY, null, null, List.of(Map.of("grade", 2)), true).status()).isEqualTo(201);
		assertThat(title(only(otherGrade))).as("다른 학년의 대강은 가지 않는다").isEqualTo("없어진 수업이 있어요");
		assertThat(body(only(otherGrade))).doesNotContain("체육대회").doesNotContain("2학년");
		assertThat(firebase.sentTo(admin)).as("스스로 한 일").isEmpty();
	}

	@Test
	void opensTheListForRequests() {
		String peer = phone(parkToken);
		String admin = phone(school.adminToken());
		String student = student(1, true, true);
		String id = request();
		assertThat(title(only(peer))).isEqualTo("수업 교체 요청이 왔어요");
		assertThat(only(peer).path("data").path("open").asString()).isEqualTo("REQUESTS");
		assertThat(body(only(peer))).startsWith("1-1 ").contains(" 국어 ↔ ").endsWith(" 수학");
		api.post("/teacher/swaps/" + id + "/acceptance", parkToken, null);
		assertThat(title(only(admin))).isEqualTo("승인할 수업 교체가 있어요");
		assertThat(firebase.sentTo(student)).as("반영하기 전").isEmpty();
		admin(HttpMethod.POST, "/swaps/" + id + "/approval", null);
		assertThat(title(only(student))).isEqualTo("수업이 교체됐어요");
		assertThat(body(only(student))).doesNotContain("1-1");
	}

	@Test
	void keepsWhatTheStudentChose() {
		String onlyNotice = student(1, false, true);
		String onlyTimetable = student(1, true, false);
		String none = student(1, true, true);
		register(none, 1, false, false);
		String moved = student(1, true, true);
		register(moved, 2, true, true);
		String teacher = phone(leeToken);
		assertThat(notice("소풍", 1).status()).isEqualTo(201);
		assertThat(title(only(onlyNotice))).isEqualTo("새 공지가 있어요");
		assertThat(body(only(onlyNotice))).isEqualTo("소풍");
		assertThat(only(onlyNotice).path("data").path("open").asString()).isEqualTo("NOTICE");
		assertThat(only(onlyNotice).path("android").path("notification").path("channel_id").asString())
			.isEqualTo("notice");

		substitute("국어", MONDAY, lee, park);
		assertThat(title(only(onlyTimetable))).isEqualTo("수업이 교체됐어요");
		assertThat(title(only(teacher))).as("교사에게는 공지를 알리지 않는다").isEqualTo("대강이 배정됐어요");
		assertThat(firebase.sentTo(none)).isEmpty();
		assertThat(firebase.sentTo(moved)).as("반을 옮기면 예전 반의 알림은 멈춘다").isEmpty();
	}

	@Test
	void stopsWhenTheOwnerLeaves() {
		String forgotten = student(1, true, true);
		assertThat(api.studentDevice(HttpMethod.DELETE, null, Map.of("address", forgotten))).isEqualTo(204);

		Response login = api.login(school.code(), "park.jh", ApiClient.PASSWORD);
		String loggedOut = phone(login.text("accessToken"));
		api.post("/auth/logout", null, Map.of("refreshToken", login.text("refreshToken")));
		assertThat(api.call(HttpMethod.PUT, "/teacher/device", login.text("accessToken"),
				Map.of("address", loggedOut, "timetable", true)).status())
			.as("로그아웃한 뒤에는 등록할 수 없다")
			.isEqualTo(401);
		String off = phone(parkToken);
		api.call(HttpMethod.PUT, "/teacher/device", parkToken, Map.of("address", off, "timetable", false));

		String oldCode = student(1, true, true);
		String stays = phone(leeToken);
		assertThat(admin(HttpMethod.POST, "/school/code", null).status()).isEqualTo(200);
		assertThat(substitute("국어", MONDAY, lee, park).status()).isEqualTo(201);
		only(stays);
		assertThat(List.of(forgotten, loggedOut, off, oldCode)).allSatisfy(
				address -> assertThat(firebase.sentTo(address)).isEmpty());
	}

	@Test
	void retriesAndForgetsUninstalledApps() {
		String busy = student(1, true, true);
		String uninstalled = student(1, true, true);
		String broken = student(1, true, true);
		firebase.fail(busy, "503 UNAVAILABLE", "500 INTERNAL");
		firebase.fail(uninstalled, "404 UNREGISTERED");
		firebase.fail(broken, "400 INVALID_ARGUMENT");
		notice("첫째", 1);
		await().untilAsserted(() -> assertThat(firebase.sentTo(busy)).hasSize(3));
		String second = student(1, true, true);
		notice("둘째", 1);
		assertThat(body(only(second))).isEqualTo("둘째");
		await().untilAsserted(() -> {
			assertThat(firebase.sentTo(busy)).hasSize(4);
			assertThat(firebase.sentTo(broken)).as("다시 보내지 않지만 등록은 남긴다").hasSize(2);
		});
		assertThat(firebase.sentTo(uninstalled)).as("지운 앱에는 더 보내지 않는다").hasSize(1);
	}

	@Test
	void checksTheRequest() {
		Map<String, Object> device = Map.of("address", address(), "grade", 1, "number", 1, "timetable", true, "notice",
				true);
		assertThat(api.studentDevice(HttpMethod.PUT, "WRONG234", device)).isEqualTo(404);
		assertThat(api.studentDevice(HttpMethod.PUT, school.code(), Map.of("address", address()))).isEqualTo(400);
		assertThat(api.call(HttpMethod.PUT, "/teacher/device", leeToken, Map.of("address", "a b", "timetable", true))
			.status()).isEqualTo(400);
		assertThat(api.call(HttpMethod.PUT, "/teacher/device", null, Map.of("address", address(), "timetable", true))
			.status()).isEqualTo(401);
	}

	private Response notice(String title, int grade) {
		return api.post("/teacher/notices", school.adminToken(), Map.of("title", title, "body", "내용", "wholeSchool", false,
				"targets", List.of(Map.of("grade", grade))));
	}

	private String student(int grade, boolean timetable, boolean notice) {
		String address = address();
		register(address, grade, timetable, notice);
		return address;
	}

	private void register(String address, int grade, boolean timetable, boolean notice) {
		assertThat(api.studentDevice(HttpMethod.PUT, school.code(), Map.of("address", address, "grade", grade, "number", 1,
				"timetable", timetable, "notice", notice)))
			.isEqualTo(204);
	}

	private String phone(String token) {
		String address = address();
		assertThat(api.call(HttpMethod.PUT, "/teacher/device", token, Map.of("address", address, "timetable", true))
			.status()).isEqualTo(204);
		return address;
	}

	private static String address() {
		return UUID.randomUUID().toString().replace("-", "").substring(0, 22);
	}

	/** 그 기기가 받은 하나뿐인 알림. */
	private JsonNode only(String address) {
		await().atMost(Duration.ofSeconds(10)).until(() -> !firebase.sentTo(address).isEmpty());
		assertThat(firebase.sentTo(address)).hasSize(1);
		return firebase.sentTo(address).getFirst();
	}

	private static String title(JsonNode message) {
		return message.path("notification").path("title").asString();
	}

	private static String body(JsonNode message) {
		return message.path("notification").path("body").asString();
	}

}
