package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 두 학급이 하루 3교시씩 수업하는 작은 학교로 편성부터 공개까지 확인한다. */
@IntegrationTest
class TimetableTests {

	@Autowired
	private ApiClient api;

	@Autowired
	@FlywayDataSource
	private DataSource ownerDataSource;

	private TestSchool school;

	private String term;

	private final List<String> classes = new ArrayList<>();

	private final List<String> lessons = new ArrayList<>();

	private String firstTeacher;

	@BeforeEach
	void createMasterData() {
		school = api.newSchool();
		term = "/terms/" + create("/terms",
				Map.of("schoolYear", 2090, "semester", 1, "startsOn", "2090-03-02", "endsOn", "2090-07-20"));
		call(HttpMethod.PUT, term + "/schedule",
				Map.of("periods",
						List.of(period("09:00", "09:45"), period("10:00", "10:45"), period("11:00", "11:45")), "grades",
						List.of(Map.of("grade", 1, "periodsByDay", List.of(3, 3, 3, 3, 3)))));
		for (int number = 1; number <= 2; number++) {
			String room = create("/rooms", Map.of("name", "1-" + number + " 교실", "type", "일반 교실"));
			classes.add(create(term + "/classes", Map.of("grade", 1, "number", number, "homeRoomId", room)));
		}
		for (String name : List.of("국어", "수학", "영어")) {
			String subject = create("/subjects", Map.of("name", name, "shortName", name));
			String teacher = create("/teachers", Map.of("name", name + " 교사", "active", true, "subjectIds", List.of()));
			firstTeacher = firstTeacher == null ? teacher : firstTeacher;
			for (String classId : classes) {
				lessons.add(create(term + "/lessons", lesson(classId, subject, teacher, List.of(2, 1, 1), List.of())));
			}
		}
	}

	@Test
	void generatesEditsAndPublishes() {
		String id = generate("초안", Map.of());
		JsonNode detail = await(id, "DONE");
		assertThat(detail.path("violations").size()).isZero();
		assertThat(detail.path("timetable").path("hardPenalty").asInt()).isZero();
		assertThat(detail.path("lessons").get(0).path("sections").get(0).path("roomId").isNull())
			.as("교실을 정하지 않으면 학급 교실을 쓴다")
			.isFalse();

		// 한 학급의 수업 두 개를 같은 시간에 두면 충돌을 알려주고 공개를 막는다.
		JsonNode first = block(detail, 0, 1);
		JsonNode second = block(detail, 0, 2);
		JsonNode conflicted = move(id, first, slot(second), false).body();
		assertThat(types(conflicted.path("violations"))).contains("CLASS_OVERLAP", "TEACHER_OVERLAP");
		Response rejected = publish(id, "2090-03-02");
		assertThat(rejected.text("code")).isEqualTo("NOT_PUBLISHABLE");
		assertThat(rejected.body().path("issues").size()).isPositive();
		assertThat(move(id, second, slot(first), true).body().path("violations").size()).isZero();

		assertThat(publish(id, "2091-03-02").status()).as("학기 밖의 날짜").isEqualTo(400);
		assertThat(publish(id, "2090-03-02").text("effectiveFrom")).isEqualTo("2090-03-02");
		assertThat(move(id, first, slot(first), false).text("code")).isEqualTo("TIMETABLE_PUBLISHED");
		assertThat(call(HttpMethod.DELETE, "/timetables/" + id, null).text("code")).isEqualTo("TIMETABLE_PUBLISHED");

		// 복사본을 고쳐 같은 날부터 다시 공개하면 이전 시간표는 초안으로 돌아간다.
		String copy = create("/timetables/" + id + "/copy", Map.of("name", "수정본"));
		assertThat(slots(get("/timetables/" + copy))).isEqualTo(slots(get("/timetables/" + id)));
		publish(copy, "2090-03-02");
		assertThat(get("/timetables/" + id).path("timetable").path("effectiveFrom").isNull()).isTrue();
		assertThat(call(HttpMethod.DELETE, "/timetables/" + copy + "/publication", null).status()).isEqualTo(200);
	}

	@Test
	void swapsLessonsTogetherOrNotAtAll() {
		String id = generate("초안", Map.of());
		JsonNode detail = await(id, "DONE");
		JsonNode first = block(detail, 0, 1);
		JsonNode second = block(detail, 0, 2);
		JsonNode option = get("/timetables/" + id + "/blocks/" + first.path("id").asString() + "/options").valueStream()
			.filter(item -> slot(item.path("slot")).equals(slot(second)))
			.findFirst()
			.orElseThrow();
		assertThat(option.path("moves").size()).isEqualTo(2);
		assertThat(option.path("problems").size()).isZero();

		List<Map<String, Object>> moves = new ArrayList<>();
		option.path("moves")
			.forEach(move -> moves.add(Map.of("blockId", move.path("blockId").asString(), "slot",
					slot(move.path("slot")), "pinned", false)));
		JsonNode swapped = moveAll(id, moves).body();
		assertThat(slot(block(swapped, 0, 1))).isEqualTo(slot(second));
		assertThat(slot(block(swapped, 0, 2))).isEqualTo(slot(first));
		assertThat(swapped.path("violations").size()).isZero();

		Map<String, Object> unknown = Map.of("blockId", UUID.randomUUID(), "slot", slot(first), "pinned", false);
		Map<String, Object> back = Map.of("blockId", first.path("id").asString(), "slot", slot(first), "pinned", false);
		assertThat(moveAll(id, List.of(back, unknown)).status()).isEqualTo(404);
		assertThat(slots(get("/timetables/" + id))).as("하나라도 옮길 수 없으면 모두 그대로 둔다").isEqualTo(slots(swapped));
	}

	@Test
	void keepsPinnedLessonsWhenGeneratingAgain() {
		String id = generate("처음", Map.of());
		JsonNode block = block(await(id, "DONE"), 0, 0);
		move(id, block, slot(block), true);

		String again = generate("다시", Map.of("keepPinnedFrom", id));
		JsonNode detail = await(again, "DONE");

		JsonNode kept = block(detail, 0, 0);
		assertThat(kept.path("pinned").asBoolean()).isTrue();
		assertThat(slot(kept)).isEqualTo(slot(block));
		assertThat(detail.path("violations").size()).isZero();
	}

	@Test
	void timetableDoesNotChangeWhenMasterDataChanges() {
		String id = generate("초안", Map.of());
		JsonNode before = await(id, "DONE").path("lessons");

		assertThat(call(HttpMethod.DELETE, term + "/lessons/" + lessons.getFirst(), null).status()).isEqualTo(204);

		assertThat(get("/timetables/" + id).path("lessons")).isEqualTo(before);
		assertThat(call(HttpMethod.DELETE, "/teachers/" + firstTeacher, null).body().path("usages").toString())
			.contains("시간표 초안");
	}

	@Test
	void reportsMasterDataProblemsBeforeGenerating() {
		// 이미 주 12시간인 학급에 4시간을 더하면 주 15교시를 넘는다.
		String subject = create("/subjects", Map.of("name", "과학", "shortName", "과학"));
		create(term + "/lessons", lesson(classes.getFirst(), subject, firstTeacher, List.of(1, 1, 1, 1), List.of()));

		JsonNode check = get(term + "/timetable-check");
		assertThat(types(check.path("errors"))).containsExactly("CLASS_OVERBOOKED");
		assertThat(check.path("errors").get(0).path("actual").asInt()).isEqualTo(16);
		assertThat(types(check.path("warnings"))).containsExactly("CLASS_HAS_EMPTY_PERIODS");
		Response rejected = call(HttpMethod.POST, term + "/timetables", Map.of("name", "초안"));
		assertThat(rejected.text("code")).isEqualTo("NOT_SCHEDULABLE");
		assertThat(get(term + "/timetables").size()).as("실패한 초안은 남지 않는다").isZero();
	}

	@Test
	void allowsOneGenerationPerSchoolAndCanStop() {
		String id = generate("초안", Map.of());

		assertThat(call(HttpMethod.POST, term + "/timetables", Map.of("name", "또")).text("code"))
			.isEqualTo("GENERATION_IN_PROGRESS");
		assertThat(call(HttpMethod.DELETE, "/timetables/" + id, null).text("code")).isEqualTo("GENERATION_IN_PROGRESS");
		assertThat(call(HttpMethod.POST, "/timetables/" + id + "/stop", null).status()).isEqualTo(200);

		String status = awaitFinished(id).path("timetable").path("status").asString();
		assertThat(status).isIn("DONE", "CANCELLED");
		assertThat(call(HttpMethod.DELETE, "/timetables/" + id, null).status()).isEqualTo(204);
	}

	@Test
	void resumesGenerationAbandonedByACrashedServer() {
		String id = generate("초안", Map.of());
		await(id, "DONE");
		JdbcClient.create(ownerDataSource)
			.sql("""
					update timetable set status = 'RUNNING', worker = :worker, heartbeat_at = now() - interval '1 minute'
					where id = cast(:id as uuid)
					""")
			.param("worker", UUID.randomUUID())
			.param("id", id)
			.update();

		assertThat(await(id, "DONE").path("violations").size()).isZero();
	}

	@Test
	void otherSchoolsCannotSeeTheTimetable() {
		String id = generate("초안", Map.of());
		await(id, "DONE");
		TestSchool other = api.newSchool();

		assertThat(api.get("/admin/timetables/" + id, other.adminToken()).status()).isEqualTo(404);
		assertThat(api.get("/admin" + term + "/timetables", other.adminToken()).status()).isEqualTo(404);
	}

	private String generate(String name, Map<String, ?> options) {
		Map<String, Object> body = new HashMap<>(options);
		body.put("name", name);
		body.put("minutes", 1);
		Response response = call(HttpMethod.POST, term + "/timetables", body);
		assertThat(response.status()).as(response.body().toString()).isEqualTo(202);
		return response.text("id");
	}

	private JsonNode await(String id, String status) {
		JsonNode detail = awaitFinished(id);
		assertThat(detail.path("timetable").path("status").asString()).isEqualTo(status);
		return detail;
	}

	private JsonNode awaitFinished(String id) {
		long deadline = System.nanoTime() + 30_000_000_000L;
		while (System.nanoTime() < deadline) {
			JsonNode detail = get("/timetables/" + id);
			if (!List.of("QUEUED", "RUNNING").contains(detail.path("timetable").path("status").asString())) {
				return detail;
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

	private Response move(String id, JsonNode block, Map<String, Integer> slot, boolean pinned) {
		return moveAll(id, List.of(Map.of("blockId", block.path("id").asString(), "slot", slot, "pinned", pinned)));
	}

	private Response moveAll(String id, List<Map<String, Object>> moves) {
		return call(HttpMethod.PUT, "/timetables/" + id + "/blocks", Map.of("moves", moves));
	}

	private Response publish(String id, String effectiveFrom) {
		return call(HttpMethod.POST, "/timetables/" + id + "/publication", Map.of("effectiveFrom", effectiveFrom));
	}

	private static JsonNode block(JsonNode detail, int lesson, int block) {
		return detail.path("lessons").get(lesson).path("blocks").get(block);
	}

	private static Map<String, Integer> slot(JsonNode block) {
		return Map.of("day", block.path("day").asInt(), "period", block.path("period").asInt());
	}

	/** 시간표를 복사해도 같은 순서로 나온다는 보장이 없으므로 원래 수업을 기준으로 비교한다. */
	private static Map<String, List<Map<String, Integer>>> slots(JsonNode detail) {
		Map<String, List<Map<String, Integer>>> slots = new HashMap<>();
		detail.path("lessons").forEach(lesson -> {
			List<Map<String, Integer>> blocks = new ArrayList<>();
			lesson.path("blocks").forEach(block -> blocks.add(slot(block)));
			slots.put(lesson.path("sourceLessonId").asString(), blocks);
		});
		return slots;
	}

	private static List<String> types(JsonNode issues) {
		List<String> types = new ArrayList<>();
		issues.forEach(issue -> types.add(issue.path("type").asString()));
		return types;
	}

	private static Map<String, String> period(String startsAt, String endsAt) {
		return Map.of("startsAt", startsAt, "endsAt", endsAt);
	}

	private static Map<String, Object> lesson(String classId, String subjectId, String teacherId, List<Integer> blocks,
			List<Map<String, Integer>> fixedSlots) {
		return Map.of("classIds", List.of(classId), "blocks", blocks, "sections",
				List.of(Map.of("subjectId", subjectId, "teacherIds", List.of(teacherId))), "fixedSlots", fixedSlots);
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
