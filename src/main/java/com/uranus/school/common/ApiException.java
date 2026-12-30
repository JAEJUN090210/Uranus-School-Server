package com.uranus.school.common;

import java.util.List;
import java.util.Map;

public class ApiException extends RuntimeException {

	private final ErrorCode code;

	private final Map<String, Object> properties;

	public ApiException(ErrorCode code) {
		this(code, code.message, Map.of());
	}

	private ApiException(ErrorCode code, String message, Map<String, Object> properties) {
		super(message);
		this.code = code;
		this.properties = properties;
	}

	public static ApiException invalid(String message) {
		return new ApiException(ErrorCode.INVALID_REQUEST, message, Map.of());
	}

	/** 삭제하려는 자료를 어디에서 쓰고 있는지 함께 알려준다. */
	public static ApiException inUse(List<String> usages) {
		return new ApiException(ErrorCode.IN_USE, ErrorCode.IN_USE.message, Map.of("usages", usages));
	}

	/** 시간표의 문제를 목록으로 함께 알려준다. */
	public static ApiException withIssues(ErrorCode code, List<?> issues) {
		return new ApiException(code, code.message, Map.of("issues", issues));
	}

	Map<String, Object> properties() {
		return properties;
	}

	public ErrorCode code() {
		return code;
	}

}
