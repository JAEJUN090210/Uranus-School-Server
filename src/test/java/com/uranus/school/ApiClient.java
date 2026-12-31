package com.uranus.school;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** 실제 앱처럼 HTTP API만 사용해 테스트 상황을 만든다. */
public class ApiClient {

	public static final String OPERATOR_TEMPORARY_PASSWORD = "Operator-temp-1";

	public static final String PASSWORD = "Changed-pass-1";

	private final MockMvc mockMvc;

	private final JsonMapper json;

	private String operatorToken;

	ApiClient(MockMvc mockMvc, JsonMapper json) {
		this.mockMvc = mockMvc;
		this.json = json;
	}

	public record Response(int status, JsonNode body) {

		public String text(String field) {
			return body.path(field).asString();
		}

	}

	public record TestSchool(String id, String code, String adminToken) {
	}

	public Response call(HttpMethod method, String path, String accessToken, Map<String, ?> body) {
		try {
			var request = MockMvcRequestBuilders.request(method, "/api/v1" + path);
			if (accessToken != null) {
				request.header("Authorization", "Bearer " + accessToken);
			}
			if (body != null) {
				request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
			}
			var response = mockMvc.perform(request).andReturn().getResponse();
			String content = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
			return new Response(response.getStatus(), content.isEmpty() ? json.createObjectNode() : json.readTree(content));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** 파일을 올리고 응답 본문을 그대로 반환한다. */
	public FileResponse upload(String path, String accessToken, byte[] file) {
		return file(MockMvcRequestBuilders.multipart("/api/v1" + path)
			.file(new MockMultipartFile("file", "upload.xlsx", null, file)), accessToken);
	}

	public FileResponse download(String path, String accessToken) {
		return file(MockMvcRequestBuilders.get("/api/v1" + path), accessToken);
	}

	private FileResponse file(AbstractMockHttpServletRequestBuilder<?> request, String accessToken) {
		try {
			var response = mockMvc.perform(request.header("Authorization", "Bearer " + accessToken))
				.andReturn()
				.getResponse();
			return new FileResponse(response.getStatus(), response.getContentAsByteArray());
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	public record FileResponse(int status, byte[] content) {

		public JsonNode json() {
			return JsonMapper.shared().readTree(content);
		}

	}

	/** 로그인하지 않은 학생의 요청. etag를 보내면 바뀌지 않았을 때 304를 받는다. */
	public StudentResponse student(String path, String schoolCode, String address, String etag) {
		var request = MockMvcRequestBuilders.get("/api/v1/student" + path)
			.header("X-School-Code", schoolCode)
			.with(sent -> {
				sent.setRemoteAddr(address);
				return sent;
			});
		if (etag != null) {
			request.header("If-None-Match", etag);
		}
		try {
			var response = mockMvc.perform(request).andReturn().getResponse();
			String content = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
			return new StudentResponse(response.getStatus(),
					content.isEmpty() ? json.createObjectNode() : json.readTree(content), response.getHeader("ETag"),
					response.getHeader("Cache-Control"));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	public record StudentResponse(int status, JsonNode body, String etag, String cacheControl) {
	}

	/** 학생의 기기 등록과 해제. 학교 코드가 null이면 보내지 않는다. */
	public int studentDevice(HttpMethod method, String schoolCode, Map<String, ?> body) {
		var request = MockMvcRequestBuilders.request(method, "/api/v1/student/device")
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(body));
		if (schoolCode != null) {
			request.header("X-School-Code", schoolCode);
		}
		try {
			return mockMvc.perform(request).andReturn().getResponse().getStatus();
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** API 키를 쓰는 외부 프로그램의 요청. 키나 학교 코드가 null이면 보내지 않는다. */
	public OpenResponse open(HttpMethod method, String path, String key, String schoolCode, String etag) {
		var request = MockMvcRequestBuilders.request(method, "/api/open/v1" + path);
		if (key != null) {
			request.header("Authorization", "Bearer " + key);
		}
		if (schoolCode != null) {
			request.header("X-School-Code", schoolCode);
		}
		if (etag != null) {
			request.header("If-None-Match", etag);
		}
		try {
			var response = mockMvc.perform(request).andReturn().getResponse();
			String content = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
			return new OpenResponse(response.getStatus(),
					content.isEmpty() ? json.createObjectNode() : json.readTree(content), response.getHeader("ETag"),
					response.getHeader("Retry-After"));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	public record OpenResponse(int status, JsonNode body, String etag, String retryAfter) {

		public String code() {
			return body.path("code").asString();
		}

	}

	public Response get(String path, String accessToken) {
		return call(HttpMethod.GET, path, accessToken, null);
	}

	public Response post(String path, String accessToken, Map<String, ?> body) {
		return call(HttpMethod.POST, path, accessToken, body);
	}

	public Response login(String schoolCode, String loginId, String password) {
		Map<String, String> body = new HashMap<>(Map.of("loginId", loginId, "password", password));
		if (schoolCode != null) {
			body.put("schoolCode", schoolCode);
		}
		return post("/auth/login", null, body);
	}

	/** 임시 비밀번호로 로그인하고 PASSWORD로 바꾼 뒤의 토큰 응답. */
	public Response activate(String schoolCode, String loginId, String temporaryPassword) {
		String token = login(schoolCode, loginId, temporaryPassword).text("accessToken");
		return post("/auth/password", token, Map.of("currentPassword", temporaryPassword, "newPassword", PASSWORD));
	}

	public synchronized String operatorToken() {
		if (operatorToken == null) {
			operatorToken = activate(null, "operator", OPERATOR_TEMPORARY_PASSWORD).text("accessToken");
		}
		return operatorToken;
	}

	/** 관리자 아이디가 admin인 새 학교. */
	public TestSchool newSchool() {
		Response school = post("/operator/schools", operatorToken(), Map.of("name", "학교 " + UUID.randomUUID()));
		Response admin = post("/operator/schools/" + school.text("id") + "/admins", operatorToken(),
				Map.of("loginId", "admin", "name", "관리자"));
		Response tokens = activate(school.text("code"), "admin", admin.text("temporaryPassword"));
		return new TestSchool(school.text("id"), school.text("code"), tokens.text("accessToken"));
	}

	/** 모든 수업의 자리를 정해 둔 학기의 시간표. 더 나은 결과를 찾지 않고 바로 끝낸다. */
	public String generate(TestSchool school, String termPath) {
		Response started = post("/admin" + termPath + "/timetables", school.adminToken(), Map.of("name", "1차", "minutes", 1));
		String path = "/admin/timetables/" + started.text("id");
		// 계산을 시작하기 전에 중지하면 결과 없이 취소된다.
		await(path, school, "RUNNING", "DONE");
		post(path + "/stop", school.adminToken(), null);
		await(path, school, "DONE");
		return started.text("id");
	}

	private void await(String path, TestSchool school, String... statuses) {
		String status = "";
		for (int i = 0; i < 300; i++) {
			status = get(path, school.adminToken()).body().path("timetable").path("status").asString();
			if (List.of(statuses).contains(status)) {
				return;
			}
			try {
				Thread.sleep(100);
			}
			catch (InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
		}
		throw new AssertionError("자동 편성이 끝나지 않았습니다: " + status);
	}

	/** 그 계정이 받은 소식의 종류. 최근 것부터이다. */
	public List<String> newsKinds(String accessToken) {
		return get("/teacher/news", accessToken).body().valueStream().map(item -> item.path("kind").asString()).toList();
	}

	/** 교사를 등록하고 계정을 발급한 응답. */
	public Response newTeacher(TestSchool school, String loginId) {
		Response teacher = post("/admin/teachers", school.adminToken(),
				Map.of("name", "김교사", "active", true, "subjectIds", List.of()));
		return post("/admin/accounts", school.adminToken(), Map.of("teacherId", teacher.text("id"), "loginId", loginId));
	}

}
