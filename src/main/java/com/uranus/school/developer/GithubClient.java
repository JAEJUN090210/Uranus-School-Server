package com.uranus.school.developer;

import java.net.http.HttpClient;
import java.time.Duration;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** GitHub에서 로그인한 사람을 확인한다. 공개된 정보만 받고, 받은 토큰은 저장하지 않는다. */
@Component
@EnableConfigurationProperties(GithubProperties.class)
class GithubClient {

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private final GithubProperties properties;

	private final RestClient http;

	GithubClient(GithubProperties properties) {
		this.properties = properties;
		var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
		requests.setReadTimeout(TIMEOUT);
		this.http = RestClient.builder().requestFactory(requests).build();
	}

	/** 이름을 정하지 않은 사람은 name이 null이다. */
	record User(long id, String login, String name) {
	}

	private record Token(@JsonProperty("access_token") String accessToken) {
	}

	String clientId() {
		requireConfigured();
		return properties.clientId();
	}

	User user(String code, String redirectUri, String codeVerifier) {
		requireConfigured();
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("client_id", properties.clientId());
		form.add("client_secret", properties.clientSecret());
		form.add("code", code);
		form.add("redirect_uri", redirectUri);
		form.add("code_verifier", codeVerifier);
		try {
			Token token = http.post()
				.uri(properties.loginUrl() + "/login/oauth/access_token")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.accept(MediaType.APPLICATION_JSON)
				.body(form)
				.retrieve()
				.body(Token.class);
			// 코드가 틀리거나 이미 쓴 것이면 GitHub은 200으로 답하면서 토큰을 주지 않는다.
			if (token == null || token.accessToken() == null) {
				throw new ApiException(ErrorCode.GITHUB_LOGIN_FAILED);
			}
			return http.get()
				.uri(properties.apiUrl() + "/user")
				.accept(MediaType.APPLICATION_JSON)
				.headers(headers -> headers.setBearerAuth(token.accessToken()))
				.retrieve()
				.body(User.class);
		}
		catch (RestClientException ex) {
			throw new ApiException(ErrorCode.GITHUB_UNAVAILABLE);
		}
	}

	private void requireConfigured() {
		if (!properties.configured()) {
			throw new ApiException(ErrorCode.GITHUB_UNAVAILABLE);
		}
	}

}
