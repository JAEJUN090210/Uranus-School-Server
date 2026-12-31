package com.uranus.school.push;

import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

import tools.jackson.databind.JsonNode;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.uranus.school.push.FirebaseProperties.ServiceAccount;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Firebase로 기기 하나에 알림을 보낸다. */
@Component
@EnableConfigurationProperties(FirebaseProperties.class)
class FirebaseClient {

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private static final Duration TOKEN_TTL = Duration.ofHours(1);

	/** 너무 많이 보냈다는 답을 받으면 Firebase가 정한 대로 적어도 이만큼 기다린다. */
	private static final Duration QUOTA_WAIT = Duration.ofMinutes(1);

	/** 기기가 꺼져 있으면 하루까지 기다렸다가 전한다. */
	private static final String KEPT = "86400s";

	private final FirebaseProperties properties;

	private final ServiceAccount account;

	private final PrivateKey privateKey;

	private final RestClient http;

	private String accessToken;

	private Instant renewAt = Instant.MIN;

	FirebaseClient(FirebaseProperties properties) {
		this.properties = properties;
		this.account = properties.configured() ? properties.account() : null;
		this.privateKey = account == null ? null : privateKey(account.privateKey());
		var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
		requests.setReadTimeout(TIMEOUT);
		this.http = RestClient.builder().requestFactory(requests).build();
	}

	enum Status {

		SENT,
		/** 앱을 지웠거나 더 쓰지 않는 기기 */
		GONE,
		/** 잠시 뒤에 다시 보내면 된다. */
		RETRY,
		/** 다시 보내도 소용없다. */
		FAILED

	}

	/** @param atLeast 다시 보내기 전에 적어도 기다릴 시간 */
	record Result(Status status, Duration atLeast) {

		static Result of(Status status) {
			return new Result(status, Duration.ZERO);
		}

	}

	private record Token(@JsonProperty("access_token") String accessToken, @JsonProperty("expires_in") long expiresIn) {
	}

	boolean configured() {
		return account != null;
	}

	Result send(String address, PushText text) {
		// tag가 같으면 알림이 하나만 남으므로, 다시 보내다가 두 번 가도 한 번만 보인다.
		Map<String, Object> message = Map.of("fid", address, "notification",
				Map.of("title", text.title(), "body", text.body()), "data", text.data(), "android",
				Map.of("priority", "HIGH", "ttl", KEPT, "notification",
						Map.of("channel_id", text.channel(), "tag", text.data().get("id"))));
		try {
			String token = accessToken();
			http.post()
				.uri(properties.apiUrl() + "/v1/projects/{project}/messages:send", account.projectId())
				.contentType(MediaType.APPLICATION_JSON)
				.headers(headers -> headers.setBearerAuth(token))
				.body(Map.of("message", message))
				.retrieve()
				.toBodilessEntity();
			return Result.of(Status.SENT);
		}
		catch (RestClientResponseException ex) {
			return failure(ex);
		}
		catch (RestClientException ex) {
			return Result.of(Status.RETRY);
		}
	}

	private Result failure(RestClientResponseException ex) {
		int status = ex.getStatusCode().value();
		if (status == 404 && "UNREGISTERED".equals(errorCode(ex))) {
			return Result.of(Status.GONE);
		}
		if (status == 401) {
			forgetToken();
			return Result.of(Status.RETRY);
		}
		Duration asked = retryAfter(ex.getResponseHeaders());
		if (status == 429) {
			return new Result(Status.RETRY, asked.compareTo(QUOTA_WAIT) > 0 ? asked : QUOTA_WAIT);
		}
		return status >= 500 ? new Result(Status.RETRY, asked) : Result.of(Status.FAILED);
	}

	private static String errorCode(RestClientResponseException ex) {
		try {
			JsonNode body = ex.getResponseBodyAs(JsonNode.class);
			return body == null ? ""
					: body.path("error")
						.path("details")
						.valueStream()
						.map(detail -> detail.path("errorCode").asString(""))
						.filter(code -> !code.isEmpty())
						.findFirst()
						.orElse("");
		}
		catch (RestClientException invalid) {
			return "";
		}
	}

	private static Duration retryAfter(HttpHeaders headers) {
		try {
			String seconds = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
			return seconds == null ? Duration.ZERO : Duration.ofSeconds(Math.clamp(Long.parseLong(seconds), 0, 600));
		}
		catch (NumberFormatException ex) {
			return Duration.ZERO;
		}
	}

	/** 키로 서명해 한 시간 동안 쓸 토큰을 받는다. 끝나기 5분 전에 새로 받는다. */
	private synchronized String accessToken() {
		Instant now = Instant.now();
		if (now.isBefore(renewAt)) {
			return accessToken;
		}
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
		form.add("assertion", assertion(now));
		Token token = http.post()
			.uri(account.tokenUri())
			.contentType(MediaType.APPLICATION_FORM_URLENCODED)
			.body(form)
			.retrieve()
			.body(Token.class);
		if (token == null || token.accessToken() == null) {
			throw new RestClientException("토큰이 비어 있습니다.");
		}
		accessToken = token.accessToken();
		renewAt = now.plusSeconds(token.expiresIn()).minus(Duration.ofMinutes(5));
		return accessToken;
	}

	private synchronized void forgetToken() {
		renewAt = Instant.MIN;
	}

	private String assertion(Instant now) {
		JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(account.email())
			.audience(account.tokenUri())
			.claim("scope", "https://www.googleapis.com/auth/firebase.messaging")
			.issueTime(Date.from(now))
			.expirationTime(Date.from(now.plus(TOKEN_TTL)))
			.build();
		SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
		try {
			jwt.sign(new RSASSASigner(privateKey));
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
		return jwt.serialize();
	}

	private static PrivateKey privateKey(String pem) {
		try {
			String encoded = pem.replaceAll("-----[A-Z ]+-----", "");
			return KeyFactory.getInstance("RSA")
				.generatePrivate(new PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(encoded)));
		}
		catch (IllegalArgumentException | GeneralSecurityException ex) {
			throw new IllegalStateException("URANUS_FIREBASE_KEY의 비공개 키를 읽을 수 없습니다.");
		}
	}

}
