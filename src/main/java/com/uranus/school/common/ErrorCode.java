package com.uranus.school.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

	INVALID_REQUEST(HttpStatus.BAD_REQUEST, "입력한 내용을 확인해 주세요."),
	PASSWORD_POLICY(HttpStatus.BAD_REQUEST, "비밀번호는 8자 이상이며 영문, 숫자, 특수문자를 모두 포함해야 합니다."),
	PASSWORD_TOO_LONG(HttpStatus.BAD_REQUEST, "비밀번호가 너무 깁니다."),
	PASSWORD_UNCHANGED(HttpStatus.BAD_REQUEST, "현재 비밀번호와 다른 비밀번호를 입력해 주세요."),
	CURRENT_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."),
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "로그인 정보가 올바르지 않습니다."),
	SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요."),
	UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
	PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "임시 비밀번호를 먼저 변경해 주세요."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
	DUPLICATE(HttpStatus.CONFLICT, "이미 등록된 내용입니다."),
	TERM_OVERLAP(HttpStatus.CONFLICT, "다른 학기와 기간이 겹칩니다."),
	IN_USE(HttpStatus.CONFLICT, "사용 중인 자료는 삭제할 수 없습니다."),
	REFERENCE_CONFLICT(HttpStatus.CONFLICT, "연결할 자료가 없거나 다른 곳에서 사용 중입니다."),
	ACCOUNT_ALREADY_LINKED(HttpStatus.CONFLICT, "이미 계정이 연결된 교사입니다."),
	LOGIN_ID_TAKEN(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다."),
	ACCOUNT_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "로그인에 여러 번 실패해 잠시 제한되었습니다. 나중에 다시 시도하거나 관리자에게 문의해 주세요.");

	final HttpStatus status;

	final String message;

	ErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

}
