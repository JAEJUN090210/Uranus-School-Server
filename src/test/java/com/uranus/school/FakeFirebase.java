package com.uranus.school;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Firebase 대신 알림을 받는 서버. 우리 키로 서명한 요청에만 토큰을 준다. */
class FakeFirebase {

	private static final String TOKEN = "firebase-token";

	private final HttpServer server;

	private final KeyPair keys;

	private final Map<String, Queue<String>> failures = new ConcurrentHashMap<>();

	private final List<JsonNode> received = new CopyOnWriteArrayList<>();

	FakeFirebase() {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
			keys = KeyPairGenerator.getInstance("RSA").generateKeyPair();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
		server.createContext("/token", this::token);
		server.createContext("/v1/projects/test-project/messages:send", this::send);
		server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
		server.start();
	}

	String url() {
		return "http://localhost:" + server.getAddress().getPort();
	}

	/** 서비스 계정의 키 파일을 Base64로 바꾼 것 */
	String key() {
		String pem = "-----BEGIN PRIVATE KEY-----\n"
				+ Base64.getMimeEncoder().encodeToString(keys.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
		return Base64.getEncoder()
			.encodeToString(JsonMapper.shared()
				.writeValueAsBytes(Map.of("type", "service_account", "project_id", "test-project", "client_email",
						"push@test-project.iam", "private_key", pem, "token_uri", url() + "/token")));
	}

	/** 그 기기에 보내는 다음 요청에 차례로 답할 오류. 상태와 errorCode를 "404 UNREGISTERED"처럼 적는다. */
	void fail(String address, String... errors) {
		failures.put(address, new ConcurrentLinkedQueue<>(List.of(errors)));
	}

	/** 그 기기가 받은 메시지. 실패로 답한 것도 들어 있다. */
	List<JsonNode> sentTo(String address) {
		return received.stream().filter(message -> message.path("fid").asString().equals(address)).toList();
	}

	private void token(HttpExchange exchange) throws IOException {
		String form = URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
				StandardCharsets.UTF_8);
		boolean valid;
		try {
			SignedJWT assertion = SignedJWT.parse(form.replaceAll(".*(?:^|&)assertion=([^&]*).*", "$1"));
			valid = assertion.verify(new RSASSAVerifier((RSAPublicKey) keys.getPublic()))
					&& "push@test-project.iam".equals(assertion.getJWTClaimsSet().getIssuer())
					&& "https://www.googleapis.com/auth/firebase.messaging"
						.equals(assertion.getJWTClaimsSet().getStringClaim("scope"));
		}
		catch (ParseException | JOSEException ex) {
			valid = false;
		}
		respond(exchange, valid ? 200 : 400,
				valid ? "{\"access_token\":\"%s\",\"expires_in\":3599}".formatted(TOKEN) : "{}");
	}

	private void send(HttpExchange exchange) throws IOException {
		if (!("Bearer " + TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
			respond(exchange, 401, "{}");
			return;
		}
		JsonNode message = JsonMapper.shared().readTree(exchange.getRequestBody().readAllBytes()).path("message");
		received.add(message);
		Queue<String> errors = failures.get(message.path("fid").asString());
		String error = errors == null ? null : errors.poll();
		if (error == null) {
			respond(exchange, 200, "{\"name\":\"projects/test-project/messages/1\"}");
			return;
		}
		String[] parts = error.split(" ");
		respond(exchange, Integer.parseInt(parts[0]),
				"{\"error\":{\"details\":[{\"@type\":\"FcmError\",\"errorCode\":\"%s\"}]}}".formatted(parts[1]));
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
