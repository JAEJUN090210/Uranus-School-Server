package com.uranus.school.viewing;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * 응답 내용으로 ETag를 만든다. 앱이 가진 것과 같으면 스프링이 본문 없이 304로 답하므로,
 * 앱은 시간표가 바뀌었는지 가볍게 확인할 수 있다.
 */
@Component
public class Etags {

	private final JsonMapper json;

	Etags(JsonMapper json) {
		this.json = json;
	}

	public <T> ResponseEntity<T> respond(T body) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noCache().cachePrivate())
			.eTag(hash(json.writeValueAsBytes(body)))
			.body(body);
	}

	private static String hash(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content), 0, 16);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
