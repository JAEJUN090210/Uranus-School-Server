package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;
import com.uranus.school.database.DatabaseScope;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 개발자 포털의 로그인, API 키 발급, 학교의 승인, 운영자의 제한. */
@IntegrationTest
class DeveloperTests {

	private static final FakeGithub GITHUB = new FakeGithub();

	private static final AtomicLong IDS = new AtomicLong(1000);

	@Autowired
	private ApiClient api;

	@Autowired
	private DatabaseScope scope;

	@Autowired
	private JdbcClient jdbc;

	private TestSchool school;

	private String developer;

	@DynamicPropertySource
	static void github(DynamicPropertyRegistry registry) {
		registry.add("uranus.github.client-id", () -> FakeGithub.CLIENT_ID);
		registry.add("uranus.github.client-secret", () -> FakeGithub.CLIENT_SECRET);
		registry.add("uranus.github.login-url", GITHUB::url);
		registry.add("uranus.github.api-url", GITHUB::url);
	}

	@BeforeEach
	void prepare() {
		school = api.newSchool();
		developer = newDeveloper();
	}

	// 로그인

	@Test
	void signsInWithGithubAndKeepsTheSameDeveloper() {
		long id = IDS.incrementAndGet();
		assertThat(api.get("/developer/auth/github", null).text("clientId")).isEqualTo(FakeGithub.CLIENT_ID);

		Response first = login(id, "octo", "null");
		assertThat(first.status()).isEqualTo(200);
		assertThat(GITHUB.lastForm()).contains("client_secret=" + FakeGithub.CLIENT_SECRET, "code_verifier=verifier",
				"redirect_uri=http%3A%2F%2Flocalhost%3A3001%2Fcallback");
		JsonNode me = api.get("/developer/me", first.text("accessToken")).body();
		assertThat(me.path("githubLogin").asString()).isEqualTo("octo");
		assertThat(me.path("name").asString()).as("이름이 없으면 아이디로 부른다").isEqualTo("octo");
		assertThat(me.path("block").isNull()).isTrue();

		JsonNode again = api.get("/developer/me", login(id, "octo-new", "\"김개발\"").text("accessToken")).body();
		assertThat(again.path("id")).isEqualTo(me.path("id"));
		assertThat(again.path("githubLogin").asString()).isEqualTo("octo-new");
		assertThat(again.path("name").asString()).isEqualTo("김개발");
	}

	@Test
	void rejectsCodesGithubDoesNotAccept() {
		Response response = githubLogin("unknown");

		assertThat(response.status()).isEqualTo(401);
		assertThat(response.text("code")).isEqualTo("GITHUB_LOGIN_FAILED");
	}

	@Test
	void refreshTokensWorkOnceAndReuseEndsTheSession() {
		String first = login(IDS.incrementAndGet(), "octo", "null").text("refreshToken");

		Response second = refresh(first);
		assertThat(second.status()).isEqualTo(200);
		assertThat(api.get("/developer/me", second.text("accessToken")).status()).isEqualTo(200);
		assertThat(refresh(first).text("code")).isEqualTo("SESSION_EXPIRED");
		assertThat(refresh(second.text("refreshToken")).status()).as("이미 쓴 토큰이 오면 세션을 끊는다").isEqualTo(401);

		String other = login(IDS.incrementAndGet(), "octo", "null").text("refreshToken");
		assertThat(api.post("/developer/auth/logout", null, Map.of("refreshToken", other)).status()).isEqualTo(204);
		assertThat(refresh(other).status()).isEqualTo(401);
		assertThat(refresh("틀린 토큰").status()).isEqualTo(401);
	}

	@Test
	void developersAndAccountsCannotUseEachOthersApis() {
		for (String path : List.of("/admin/api-keys", "/teacher/timetable", "/operator/developers", "/auth/me")) {
			assertThat(api.get(path, developer).status()).as(path).isEqualTo(403);
		}
		assertThat(api.get("/developer/keys", school.adminToken()).status()).isEqualTo(403);
		assertThat(api.get("/developer/keys", api.operatorToken()).status()).isEqualTo(403);
		assertThat(api.get("/developer/keys", null).status()).isEqualTo(401);
		assertThat(api.get("/operator/developers", school.adminToken()).status()).isEqualTo(403);
		String teacher = api
			.activate(school.code(), "kim.gs", api.newTeacher(school, "kim.gs").text("temporaryPassword"))
			.text("accessToken");
		assertThat(api.get("/admin/api-keys", teacher).status()).as("일반 교사").isEqualTo(403);
	}

	// 키 발급

	@Test
	void keysForStudentViewsAreIssuedWithoutApproval() {
		Response created = create(school.code().toLowerCase(), List.of(), null);

		assertThat(created.status()).isEqualTo(201);
		String secret = created.text("secret");
		assertThat(secret).startsWith("uranus_").hasSizeGreaterThan(40);
		JsonNode key = created.body().path("key");
		assertThat(secret).endsWith(key.path("hint").asString());
		assertThat(key.path("school").path("id").asString()).isEqualTo(school.id());
		assertThat(key.path("permissions").size()).isZero();
		assertThat(key.path("request").isNull()).isTrue();

		JsonNode listed = api.get("/developer/keys", developer).body();
		assertThat(listed.size()).isOne();
		assertThat(listed.toString()).doesNotContain(secret).doesNotContain(school.code());
		assertThat(scope.platform(() -> jdbc.sql("select count(*) from api_key where secret_hash = :secret")
			.param("secret", secret)
			.query(Long.class)
			.single())).as("값 그대로 저장하지 않는다").isZero();
		assertThat(api.get("/admin/api-keys", school.adminToken()).body().size()).as("승인할 것이 없는 키").isZero();
		assertThat(api.post("/admin/api-keys/" + id(created) + "/stop", school.adminToken(), Map.of()).status())
			.isEqualTo(404);
	}

	@Test
	void wrongSchoolCodesAndMissingFieldsAreRejected() {
		assertThat(create("WRONG234", List.of(), null).text("code")).isEqualTo("SCHOOL_CODE_NOT_FOUND");
		assertThat(create(school.code(), List.of("ACCOUNTS"), "용도").status()).as("없는 조회").isEqualTo(400);
		assertThat(create(school.code(), List.of("SETTINGS"), " ").status()).as("용도 없음").isEqualTo(400);
		assertThat(create(school.code(), List.of("CHANGE_REASONS"), "용도").status()).as("사유만 신청").isEqualTo(400);
		assertThat(api.get("/developer/keys", developer).body().size()).as("실패하면 키도 남지 않는다").isZero();
	}

	@Test
	void developersCanHaveFiveKeys() {
		String first = id(create(school.code(), List.of(), null));
		for (int i = 0; i < 4; i++) {
			assertThat(create(school.code(), List.of(), null).status()).isEqualTo(201);
		}

		assertThat(create(school.code(), List.of(), null).text("code")).isEqualTo("API_KEY_LIMIT");
		assertThat(api.call(HttpMethod.DELETE, "/developer/keys/" + first, developer, null).status()).isEqualTo(204);
		assertThat(create(school.code(), List.of(), null).status()).isEqualTo(201);
	}

	@Test
	void reissuingReplacesTheSecretAndKeepsPermissions() {
		Response created = create(school.code(), List.of("SETTINGS"), "설정을 보여줍니다.");
		approve(created);

		Response reissued = api.post("/developer/keys/" + id(created) + "/secret", developer, null);

		assertThat(reissued.status()).isEqualTo(200);
		assertThat(reissued.text("secret")).isNotEqualTo(created.text("secret"));
		assertThat(names(reissued.body().path("key").path("permissions"))).containsExactly("SETTINGS");
	}

	@Test
	void developersCannotTouchOthersKeys() {
		String id = id(create(school.code(), List.of("SETTINGS"), "용도"));
		String other = newDeveloper();

		assertThat(api.get("/developer/keys", other).body().size()).isZero();
		assertThat(api.post("/developer/keys/" + id + "/secret", other, null).status()).isEqualTo(404);
		assertThat(api.call(HttpMethod.DELETE, "/developer/keys/" + id, other, null).status()).isEqualTo(404);
		assertThat(api.call(HttpMethod.DELETE, "/developer/keys/" + id + "/request", other, null).status())
			.isEqualTo(404);
		assertThat(request(other, id, List.of("DRAFTS"), "용도").status()).isEqualTo(404);
	}

	// 학교의 승인

	@Test
	void otherViewsNeedTheSchoolsApproval() {
		Response created = create(school.code(), List.of("CHANGE_REASONS", "CHANGES"), " 바뀐 수업을 알려줍니다. ");
		JsonNode waiting = api.get("/admin/api-keys", school.adminToken()).body().get(0);
		assertThat(waiting.path("developer").path("githubLogin").asString()).startsWith("dev-");
		assertThat(waiting.path("request").path("purpose").asString()).isEqualTo("바뀐 수업을 알려줍니다.");
		assertThat(waiting.path("request").path("status").asString()).isEqualTo("PENDING");
		assertThat(names(waiting.path("request").path("permissions"))).containsExactly("CHANGES", "CHANGE_REASONS");
		assertThat(waiting.path("permissions").size()).as("승인 전").isZero();
		assertThat(request(developer, id(created), List.of("DRAFTS"), "용도").text("code"))
			.isEqualTo("API_REQUEST_PENDING");

		assertThat(names(approve(created).body().path("permissions"))).containsExactly("CHANGES", "CHANGE_REASONS");
		assertThat(approve(created).text("code")).as("두 번 승인").isEqualTo("API_REQUEST_CLOSED");

		assertThat(request(developer, id(created), List.of("CHANGES"), "용도").status()).as("이미 승인받은 조회")
			.isEqualTo(400);
		assertThat(request(developer, id(created), List.of("CHANGES", "DRAFTS"), "용도").status()).isEqualTo(200);
		JsonNode more = api.get("/admin/api-keys", school.adminToken()).body().get(0);
		assertThat(names(more.path("request").path("permissions"))).as("새로 쓸 것만 묻는다").containsExactly("DRAFTS");
		assertThat(names(approve(created).body().path("permissions"))).containsExactly("CHANGES", "CHANGE_REASONS",
				"DRAFTS");
	}

	@Test
	void rejectedRequestsShowTheReasonAndCanBeSentAgain() {
		Response created = create(school.code(), List.of("DRAFTS"), "용도");

		Response rejected = api.post("/admin/api-key-requests/" + requestId(created) + "/rejection", school.adminToken(),
				Map.of("reason", "초안은 공개하지 않습니다."));

		assertThat(rejected.status()).isEqualTo(200);
		JsonNode mine = api.get("/developer/keys", developer).body().get(0);
		assertThat(mine.path("request").path("status").asString()).isEqualTo("REJECTED");
		assertThat(mine.path("request").path("reason").asString()).isEqualTo("초안은 공개하지 않습니다.");
		assertThat(mine.path("permissions").size()).isZero();
		assertThat(request(developer, id(created), List.of("SETTINGS"), "용도").status()).isEqualTo(200);
	}

	@Test
	void withdrawnRequestsCannotBeApproved() {
		Response created = create(school.code(), List.of("DRAFTS"), "용도");
		String requestId = requestId(created);
		String path = "/developer/keys/" + id(created) + "/request";

		assertThat(api.call(HttpMethod.DELETE, path, developer, null).body().path("request").isNull()).isTrue();
		assertThat(api.call(HttpMethod.DELETE, path, developer, null).text("code")).isEqualTo("API_REQUEST_CLOSED");
		assertThat(api.post("/admin/api-key-requests/" + requestId + "/approval", school.adminToken(), null)
			.text("code")).isEqualTo("API_REQUEST_CLOSED");
	}

	@Test
	void schoolsSeeOnlyTheirOwnKeys() {
		Response created = create(school.code(), List.of("SETTINGS"), "용도");
		TestSchool other = api.newSchool();

		assertThat(api.get("/admin/api-keys", other.adminToken()).body().size()).isZero();
		assertThat(api.post("/admin/api-key-requests/" + requestId(created) + "/approval", other.adminToken(), null)
			.text("code")).isEqualTo("API_REQUEST_CLOSED");
		assertThat(api.post("/admin/api-keys/" + id(created) + "/stop", other.adminToken(), Map.of()).status())
			.isEqualTo(404);
		assertThat(scope.school(UUID.fromString(other.id()),
				() -> jdbc.sql("select count(*) from developer").query(Long.class).single()))
			.as("우리 학교의 키가 없는 개발자").isZero();
	}

	@Test
	void schoolsCanStopAndResumeKeys() {
		Response created = create(school.code(), List.of("SETTINGS"), "용도");
		approve(created);
		String path = "/admin/api-keys/" + id(created) + "/stop";

		assertThat(api.post(path, school.adminToken(), Map.of()).body().path("schoolStop").path("reason").isNull())
			.as("이유는 적지 않아도 된다").isTrue();
		assertThat(mine().path("schoolStop").path("at").asString()).isNotEmpty();

		assertThat(api.call(HttpMethod.DELETE, path, school.adminToken(), null).status()).isEqualTo(200);
		assertThat(mine().path("schoolStop").isNull()).isTrue();
		assertThat(names(mine().path("permissions"))).as("승인은 그대로 남는다").containsExactly("SETTINGS");
	}

	// 운영자의 제한

	@Test
	void operatorsSeeEveryKeyAndCanStopThem() {
		String id = id(create(school.code(), List.of(), null));
		String path = "/operator/api-keys/" + id + "/stop";

		assertThat(operatorView().path("keys").get(0).path("id").asString()).as("승인이 필요 없던 키도 보인다")
			.isEqualTo(id);
		assertThat(api.post(path, api.operatorToken(), Map.of("reason", " ")).status()).as("이유는 꼭 적는다")
			.isEqualTo(400);
		assertThat(api.post(path, api.operatorToken(), Map.of("reason", "너무 자주 부릅니다.")).status()).isEqualTo(200);
		assertThat(mine().path("operatorStop").path("reason").asString()).isEqualTo("너무 자주 부릅니다.");

		assertThat(api.call(HttpMethod.DELETE, path, api.operatorToken(), null).status()).isEqualTo(200);
		assertThat(mine().path("operatorStop").isNull()).isTrue();
		assertThat(api.post("/operator/api-keys/" + UUID.randomUUID() + "/stop", api.operatorToken(),
				Map.of("reason", "이유")).status()).isEqualTo(404);
	}

	@Test
	void blockedDevelopersSeeTheReasonButCannotMakeKeys() {
		String id = id(create(school.code(), List.of(), null));
		String path = "/operator/developers/" + api.get("/developer/me", developer).text("id") + "/block";
		assertThat(api.post(path, api.operatorToken(), Map.of("reason", "학교의 자료를 공개했습니다.")).status())
			.isEqualTo(200);

		assertThat(api.get("/developer/me", developer).body().path("block").path("reason").asString())
			.isEqualTo("학교의 자료를 공개했습니다.");
		assertThat(create(school.code(), List.of(), null).text("code")).isEqualTo("DEVELOPER_BLOCKED");
		assertThat(api.post("/developer/keys/" + id + "/secret", developer, null).text("code"))
			.isEqualTo("DEVELOPER_BLOCKED");
		assertThat(request(developer, id, List.of("DRAFTS"), "용도").text("code")).isEqualTo("DEVELOPER_BLOCKED");

		assertThat(api.call(HttpMethod.DELETE, path, api.operatorToken(), null).body().path("block").isNull()).isTrue();
		assertThat(create(school.code(), List.of(), null).status()).isEqualTo(201);
	}

	private String newDeveloper() {
		long id = IDS.incrementAndGet();
		return login(id, "dev-" + id, "\"개발자\"").text("accessToken");
	}

	private Response login(long id, String login, String nameJson) {
		String code = UUID.randomUUID().toString();
		GITHUB.allow(code, id, login, nameJson);
		return githubLogin(code);
	}

	private Response githubLogin(String code) {
		return api.post("/developer/auth/github", null,
				Map.of("code", code, "redirectUri", "http://localhost:3001/callback", "codeVerifier", "verifier"));
	}

	private Response refresh(String token) {
		return api.post("/developer/auth/refresh", null, Map.of("refreshToken", token));
	}

	private Response create(String schoolCode, List<String> permissions, String purpose) {
		Map<String, Object> body = new HashMap<>(
				Map.of("schoolCode", schoolCode, "name", "우리 반 시간표", "permissions", permissions));
		body.put("purpose", purpose);
		return api.post("/developer/keys", developer, body);
	}

	private Response request(String token, String keyId, List<String> permissions, String purpose) {
		return api.post("/developer/keys/" + keyId + "/request", token,
				Map.of("permissions", permissions, "purpose", purpose));
	}

	/** 그 키의 가장 최근 신청을 승인한다. */
	private Response approve(Response created) {
		return api.post("/admin/api-key-requests/" + requestId(created) + "/approval", school.adminToken(), null);
	}

	private String requestId(Response created) {
		return api.get("/developer/keys", developer)
			.body()
			.valueStream()
			.filter(key -> key.path("id").asString().equals(id(created)))
			.findFirst()
			.orElseThrow()
			.path("request")
			.path("id")
			.asString();
	}

	private JsonNode mine() {
		return api.get("/developer/keys", developer).body().get(0);
	}

	private JsonNode operatorView() {
		String id = api.get("/developer/me", developer).text("id");
		return api.get("/operator/developers", api.operatorToken())
			.body()
			.valueStream()
			.filter(item -> item.path("developer").path("id").asString().equals(id))
			.findFirst()
			.orElseThrow();
	}

	private static String id(Response created) {
		return created.body().path("key").path("id").asString();
	}

	private static List<String> names(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

}
