package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.StudentResponse;
import com.uranus.school.ApiClient.TestSchool;
import com.uranus.school.database.DatabaseScope;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 1-1, 1-2, 2-1이 있는 학교. 교사는 이서연과 박지훈이다. */
@IntegrationTest
class NoticeTests {

	private static final String ALL = null;

	@Autowired
	private ApiClient api;

	@Autowired
	private DatabaseScope scope;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private JdbcConnectionDetails database;

	private TestSchool school;

	private String term;

	private String lee;

	private String park;

	@BeforeEach
	void openTerm() {
		school = api.newSchool();
		term = newTerm(LocalDate.now().minusWeeks(1), 1);
		lee = teacher("이서연", "lee.sy");
		park = teacher("박지훈", "park.jh");
	}

	private String newTerm(LocalDate startsOn, int semester) {
		String path = "/terms/" + create("/terms", Map.of("schoolYear", 2030, "semester", semester, "startsOn",
				startsOn.toString(), "endsOn", startsOn.plusMonths(3).toString()));
		create(path + "/classes", Map.of("grade", 1, "number", 1));
		create(path + "/classes", Map.of("grade", 1, "number", 2));
		create(path + "/classes", Map.of("grade", 2, "number", 1));
		return path;
	}

	@Test
	void studentsSeeNoticesForTheirSchoolGradeAndClass() {
		write(school.adminToken(), "학교 전체", ALL);
		write(lee, "1학년", "1");
		write(lee, "1-2와 2학년", "1-2", "2");

		assertThat(titles(1, 1)).as("최근 것부터").containsExactly("1학년", "학교 전체");
		assertThat(titles(1, 2)).containsExactly("1-2와 2학년", "1학년", "학교 전체");
		assertThat(titles(2, 1)).containsExactly("1-2와 2학년", "학교 전체");
		assertThat(student(3, 1).status()).as("없는 반").isEqualTo(404);
		assertThat(api.student("/notices?grade=1&number=1", "WRONG234", "10.4.0.2", null).status()).isEqualTo(404);

		StudentResponse first = student(1, 1);
		assertThat(api.student("/notices?grade=1&number=1", school.code(), "10.4.0.1", first.etag()).status())
			.isEqualTo(304);
		assertThat(api.get("/teacher/notices", park).body().size()).as("교사는 모든 공지를 본다").isEqualTo(3);
	}

	@Test
	void authorNamesFollowTheSchoolSetting() {
		write(lee, "안내", "1");
		assertThat(student(1, 1).body().get(0).path("author").asString()).isEqualTo("이*연");
		assertThat(student(1, 1).body().get(0).path("mine").asBoolean()).isFalse();
		admin(HttpMethod.PUT, "/settings", Map.of("teacherNameVisibility", "HIDDEN", "swapApproval", "PEER_AND_ADMIN",
				"maxDailyLessons", 5, "maxConsecutiveLessons", 3));
		assertThat(student(1, 1).body().get(0).path("author").isNull()).isTrue();
		assertThat(student(1, 1).body().toString()).doesNotContain("이서연");
		assertThat(api.get("/teacher/notices", park).body().get(0).path("author").asString()).isEqualTo("이서연");
	}

	@Test
	void onlyTheAuthorEditsAndTheAdminCanDelete() {
		String id = write(lee, "안내", "1", "1-2", "1").text("id");
		JsonNode notice = api.get("/teacher/notices", lee).body().get(0);
		assertThat(notice.path("mine").asBoolean()).isTrue();
		assertThat(notice.path("editedAt").isNull()).isTrue();
		assertThat(notice.path("targets").toString()).as("학년 전체를 고르면 그 학년의 반은 뺀다")
			.isEqualTo("[{\"grade\":1,\"number\":null}]");

		Response edited = edit(lee, id, "고친 안내", "2-1");
		assertThat(edited.status()).as(edited.body().toString()).isEqualTo(200);
		assertThat(edited.body().path("editedAt").isNull()).isFalse();
		assertThat(titles(1, 1)).isEmpty();
		assertThat(titles(2, 1)).containsExactly("고친 안내");

		assertThat(edit(park, id, "남의 글", "1").status()).isEqualTo(403);
		assertThat(edit(school.adminToken(), id, "남의 글", "1").status()).as("관리자도 고치지는 못한다").isEqualTo(403);
		assertThat(delete(park, id)).isEqualTo(403);
		assertThat(delete(api.newSchool().adminToken(), id)).as("다른 학교").isEqualTo(404);
		assertThat(delete(school.adminToken(), id)).isEqualTo(204);
		assertThat(delete(lee, write(lee, "안내", "1").text("id"))).isEqualTo(204);
		assertThat(titles(2, 1)).isEmpty();
	}

	@Test
	void rejectsWrongTargetsAndLongText() {
		assertThat(write(lee, "학교 전체", ALL).status()).as("학교 전체는 관리자만").isEqualTo(403);
		assertThat(write(lee, "대상 없음").status()).isEqualTo(400);
		assertThat(write(lee, "없는 반", "2-9").status()).isEqualTo(400);
		assertThat(write(lee, "가".repeat(101), "1").body().path("fields").has("title")).isTrue();
		assertThat(write(lee, " ", "1").status()).isEqualTo(400);
		assertThat(api.post("/teacher/notices", null, Map.of()).status()).isEqualTo(401);
	}

	@Test
	void theAdminPinsUpToThreeNotices() {
		String first = write(lee, "첫째", "1").text("id");
		String second = write(lee, "둘째", "1").text("id");
		String third = write(lee, "셋째", "1").text("id");
		String fourth = write(lee, "넷째", "1").text("id");
		assertThat(api.call(HttpMethod.PUT, "/admin/notices/" + first + "/pin", lee, Map.of("pinned", true)).status())
			.isEqualTo(403);
		for (String id : List.of(first, second, third, first)) {
			assertThat(pin(id, true).status()).isEqualTo(200);
		}
		assertThat(pin(fourth, true).text("code")).isEqualTo("PIN_LIMIT");
		assertThat(pin(second, false).status()).isEqualTo(200);
		assertThat(titles(1, 1)).as("고정한 것부터").containsExactly("셋째", "첫째", "넷째", "둘째");
		assertThat(api.get("/teacher/notices", lee).body().get(0).path("editedAt").isNull()).as("고정은 수정이 아니다")
			.isTrue();
	}

	@Test
	void newNoticesAreNewsOnlyForTheirStudents() {
		write(school.adminToken(), "학교 전체", ALL);
		write(lee, "1학년", "1");
		String id = write(lee, "1-2", "1-2").text("id");
		assertThat(newsTitles(1, 1)).containsExactly("1학년", "학교 전체");
		assertThat(newsTitles(1, 2)).containsExactly("1-2", "1학년", "학교 전체");
		assertThat(newsTitles(2, 1)).containsExactly("학교 전체");
		assertThat(api.newsKinds(park)).as("교사에게는 알리지 않는다").isEmpty();
		edit(lee, id, "고친 1-2", "1-2");
		assertThat(newsTitles(1, 2)).as("고친 것은 알리지 않는다").hasSize(3);
		delete(lee, id);
		assertThat(newsTitles(1, 2)).as("지운 공지는 알리지 않는다").containsExactly("1학년", "학교 전체");
	}

	@Test
	void showsNewsOfTheLastDayAndDeletesItAfterThirtyDays() {
		write(lee, "이틀 전", "1");
		age("2 days");
		write(lee, "오늘", "1");
		assertThat(newsTitles(1, 1)).containsExactly("오늘");
		assertThat(countNews()).isEqualTo(2);
		age("31 days");
		write(lee, "다음", "1");
		assertThat(countNews()).isEqualTo(1);
	}

	private void age(String interval) {
		// 앱의 역할은 소식을 고칠 수 없으므로 테이블 소유자로 바꾼다.
		JdbcClient.create(new DriverManagerDataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword()))
			.sql("update news set created_at = created_at - cast(:interval as interval) where school_id = :school")
			.param("interval", interval)
			.param("school", UUID.fromString(school.id()))
			.update();
	}

	private int countNews() {
		return scope.school(UUID.fromString(school.id()),
				() -> jdbc.sql("select count(*) from news").query(Integer.class).single());
	}

	private List<String> newsTitles(int grade, int number) {
		return api.student("/news?grade=" + grade + "&number=" + number, school.code(), "10.4.0.1", null)
			.body()
			.valueStream()
			.map(item -> item.path("detail").path("title").asString())
			.toList();
	}

	@Test
	void belongsToTheTermAndKeepsItFromBeingDeleted() {
		write(lee, "안내", "1");
		for (JsonNode item : admin(HttpMethod.GET, term + "/classes", null).body()) {
			admin(HttpMethod.DELETE, term + "/classes/" + item.path("id").asString(), null);
		}
		Response refused = admin(HttpMethod.DELETE, term, null);
		assertThat(refused.text("code")).isEqualTo("IN_USE");
		assertThat(refused.body().path("usages").toString()).contains("공지 안내");

		TestSchool empty = api.newSchool();
		assertThat(api.get("/teacher/notices", empty.adminToken()).body().size()).isZero();
		assertThat(write(empty.adminToken(), "학기가 없는 학교", ALL).text("code")).isEqualTo("NO_TERM");
	}

	/** 대상은 "1"(1학년)이나 "1-2"로 적고, null이면 학교 전체이다. */
	private static Map<String, Object> notice(String title, String... targets) {
		boolean whole = targets.length == 1 && targets[0] == null;
		return Map.of("title", title, "body", "내용\nhttps://example.com", "wholeSchool", whole, "targets",
				whole ? List.of() : List.of(targets).stream().map(target -> {
					String[] parts = target.split("-");
					Map<String, Object> item = new HashMap<>(Map.of("grade", Integer.valueOf(parts[0])));
					item.put("number", parts.length > 1 ? Integer.valueOf(parts[1]) : null);
					return item;
				}).toList());
	}

	private Response write(String token, String title, String... targets) {
		return api.post("/teacher/notices", token, notice(title, targets));
	}

	private Response edit(String token, String id, String title, String... targets) {
		return api.call(HttpMethod.PUT, "/teacher/notices/" + id, token, notice(title, targets));
	}

	private int delete(String token, String id) {
		return api.call(HttpMethod.DELETE, "/teacher/notices/" + id, token, null).status();
	}

	private Response pin(String id, boolean pinned) {
		return admin(HttpMethod.PUT, "/notices/" + id + "/pin", Map.of("pinned", pinned));
	}

	private StudentResponse student(int grade, int number) {
		return api.student("/notices?grade=" + grade + "&number=" + number, school.code(), "10.4.0.1", null);
	}

	private List<String> titles(int grade, int number) {
		return student(grade, number).body().valueStream().map(item -> item.path("title").asString()).toList();
	}

	private String teacher(String name, String loginId) {
		String id = create("/teachers", Map.of("name", name, "active", true, "subjectIds", List.of()));
		Response issued = admin(HttpMethod.POST, "/accounts", Map.of("teacherId", id, "loginId", loginId));
		return api.activate(school.code(), loginId, issued.text("temporaryPassword")).text("accessToken");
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
