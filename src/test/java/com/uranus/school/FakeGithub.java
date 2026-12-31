package com.uranus.school;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** GitHub 대신 로그인을 확인해 주는 서버. 코드는 한 번만 쓸 수 있다. */
class FakeGithub {

	static final String CLIENT_ID = "test-client";

	static final String CLIENT_SECRET = "test-secret";

	private final HttpServer server;

	private final Map<String, String> users = new ConcurrentHashMap<>();

	private volatile String lastForm = "";

	FakeGithub() {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		server.createContext("/login/oauth/access_token", this::token);
		server.createContext("/user", this::user);
		server.start();
	}

	String url() {
		return "http://localhost:" + server.getAddress().getPort();
	}

	/** @param nameJson 이름을 정하지 않은 사람은 "null" */
	void allow(String code, long id, String login, String nameJson) {
		users.put(code, "{\"id\":%d,\"login\":\"%s\",\"name\":%s,\"type\":\"User\"}".formatted(id, login, nameJson));
	}

	String lastForm() {
		return lastForm;
	}

	private void token(HttpExchange exchange) throws IOException {
		lastForm = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		String code = lastForm.replaceAll(".*(?:^|&)code=([^&]*).*", "$1");
		String user = users.remove(code);
		if (user == null) {
			respond(exchange, 200, "{\"error\":\"bad_verification_code\"}");
			return;
		}
		users.put("Bearer token-" + code, user);
		respond(exchange, 200, "{\"access_token\":\"token-%s\",\"token_type\":\"bearer\"}".formatted(code));
	}

	private void user(HttpExchange exchange) throws IOException {
		String user = users.get(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
		respond(exchange, user == null ? 401 : 200, user == null ? "{}" : user);
	}

	private static void respond(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
		exchange.sendResponseHeaders(status, bytes.length);
		try (exchange) {
			exchange.getResponseBody().write(bytes);
		}
	}

}
