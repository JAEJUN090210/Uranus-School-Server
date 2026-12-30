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

	/** 같은 시간에 수업하는 학급을 함께 알려준다. */
	public static ApiException teacherBusy(String classes) {
		return new ApiException(ErrorCode.TEACHER_BUSY, "같은 시간에 " + classes + " 수업이 있는 교사입니다.",
				Map.of("classes", classes));
	}

	/** 교체할 수 없는 이유를 problem으로 구분할 수 있게 한다. */
	public static ApiException notSwappable(String problem, String message) {
		return new ApiException(ErrorCode.NOT_SWAPPABLE, message, Map.of("problem", problem));
	}

	Map<String, Object> properties() {
		return properties;
	}

	public ErrorCode code() {
		return code;
	}

}
