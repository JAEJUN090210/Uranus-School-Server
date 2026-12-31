package com.uranus.school.push;

import java.util.Base64;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param key Firebase 서비스 계정의 비공개 키 파일을 Base64로 바꾼 것. 비어 있으면 푸시를 보내지 않는다. */
@ConfigurationProperties("uranus.firebase")
record FirebaseProperties(String key, String apiUrl) {

	/** 키 파일에서 쓰는 것 */
	record ServiceAccount(@JsonProperty("project_id") String projectId, @JsonProperty("client_email") String email,
			@JsonProperty("private_key") String privateKey, @JsonProperty("token_uri") String tokenUri) {
	}

	boolean configured() {
		return !key.isBlank();
	}

	/** 원인에는 키의 일부가 들어갈 수 있으므로 남기지 않는다. */
	ServiceAccount account() {
		try {
			ServiceAccount account = JsonMapper.shared()
				.readerFor(ServiceAccount.class)
				.readValue(Base64.getMimeDecoder().decode(key.strip()));
			if (account.projectId() != null && account.email() != null && account.privateKey() != null
					&& account.tokenUri() != null) {
				return account;
			}
		}
		catch (IllegalArgumentException | JacksonException ex) {
			// 아래에서 알린다.
		}
		throw new IllegalStateException("URANUS_FIREBASE_KEY는 Firebase 서비스 계정의 키 파일을 Base64로 바꾼 값이어야 합니다.");
	}

}
