package com.uranus.school.common;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

	INVALID_REQUEST(HttpStatus.BAD_REQUEST, "입력한 내용을 확인해 주세요."),
	EXCEL_INVALID(HttpStatus.BAD_REQUEST, "엑셀 파일에 고칠 내용이 있어 아무것도 저장하지 않았습니다."),
	PASSWORD_POLICY(HttpStatus.BAD_REQUEST, "비밀번호는 8자 이상이며 영문, 숫자, 특수문자를 모두 포함해야 합니다."),
	PASSWORD_TOO_LONG(HttpStatus.BAD_REQUEST, "비밀번호가 너무 깁니다."),
	PASSWORD_UNCHANGED(HttpStatus.BAD_REQUEST, "현재 비밀번호와 다른 비밀번호를 입력해 주세요."),
	CURRENT_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "현재 비밀번호가 올바르지 않습니다."),
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "로그인 정보가 올바르지 않습니다."),
	GITHUB_LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "GitHub 로그인을 마치지 못했습니다. 다시 로그인해 주세요."),
	INVALID_API_KEY(HttpStatus.UNAUTHORIZED, "API 키가 올바르지 않습니다."),
	SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요."),
	UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
	PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "임시 비밀번호를 먼저 변경해 주세요."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
	API_PERMISSION_REQUIRED(HttpStatus.FORBIDDEN, "학교 관리자의 승인이 필요한 조회입니다."),
	API_KEY_STOPPED(HttpStatus.FORBIDDEN, "사용이 중지된 API 키입니다."),
	API_KEY_SCHOOL_MISMATCH(HttpStatus.FORBIDDEN, "이 API 키를 발급받은 학교의 코드가 아닙니다."),
	DEVELOPER_BLOCKED(HttpStatus.FORBIDDEN, "운영자가 사용을 제한한 개발자입니다."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "대상을 찾을 수 없습니다."),
	DUPLICATE(HttpStatus.CONFLICT, "이미 등록된 내용입니다."),
	TERM_OVERLAP(HttpStatus.CONFLICT, "다른 학기와 기간이 겹칩니다."),
	IN_USE(HttpStatus.CONFLICT, "사용 중인 자료는 삭제할 수 없습니다."),
	REFERENCE_CONFLICT(HttpStatus.CONFLICT, "연결할 자료가 없거나 다른 곳에서 사용 중입니다."),
	ACCOUNT_ALREADY_LINKED(HttpStatus.CONFLICT, "이미 계정이 연결된 교사입니다."),
	GENERATION_IN_PROGRESS(HttpStatus.CONFLICT, "자동 편성이 진행 중입니다. 끝난 뒤에 다시 시도해 주세요."),
	NOT_SCHEDULABLE(HttpStatus.CONFLICT, "기초 자료에 문제가 있어 편성할 수 없습니다."),
	TIMETABLE_PUBLISHED(HttpStatus.CONFLICT, "공개한 시간표는 바꿀 수 없습니다. 복사한 초안을 수정해 주세요."),
	NOT_PUBLISHABLE(HttpStatus.CONFLICT, "반드시 지킬 조건을 어긴 시간표는 공개할 수 없습니다."),
	CHANGES_WILL_BE_CANCELLED(HttpStatus.CONFLICT, "시간표를 바꾸면 취소되는 대강, 교체, 보강이 있습니다."),
	RETURN_CLASH(HttpStatus.CONFLICT, "되돌아올 수업이 같은 시간의 다른 수업과 겹칩니다."),
	LESSON_STARTED(HttpStatus.CONFLICT, "이미 시작한 수업은 바꿀 수 없습니다."),
	TEACHER_BUSY(HttpStatus.CONFLICT, "같은 시간에 다른 수업이 있는 교사입니다."),
	CLASS_BUSY(HttpStatus.CONFLICT, "같은 시간에 다른 수업이 있는 학급입니다. 그 수업을 먼저 삭제해 주세요."),
	ROOM_BUSY(HttpStatus.CONFLICT, "같은 시간에 다른 수업이 사용하는 교실입니다."),
	TEACHER_UNAVAILABLE(HttpStatus.CONFLICT, "그 시간에 수업할 수 없는 교사입니다."),
	NOT_SWAPPABLE(HttpStatus.CONFLICT, "두 수업을 교체할 수 없습니다."),
	SWAP_CLOSED(HttpStatus.CONFLICT, "이미 처리되었거나 기한이 지난 요청입니다."),
	REQUEST_CLOSED(HttpStatus.CONFLICT, "이미 처리되었거나 기한이 지난 신청입니다."),
	REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "이미 신청하고 답을 기다리는 수업입니다."),
	NO_ACCOUNT(HttpStatus.CONFLICT, "로그인 계정이 없는 교사에게는 신청할 수 없습니다."),
	ALREADY_SUBSTITUTED(HttpStatus.CONFLICT, "이미 대강을 배정한 수업입니다."),
	PIN_LIMIT(HttpStatus.CONFLICT, "공지는 3개까지 고정할 수 있습니다. 다른 공지의 고정을 먼저 풀어 주세요."),
	NO_TERM(HttpStatus.CONFLICT, "학기를 먼저 등록해 주세요."),
	API_KEY_LIMIT(HttpStatus.CONFLICT, "API 키는 5개까지 만들 수 있습니다. 쓰지 않는 키를 먼저 삭제해 주세요."),
	API_REQUEST_PENDING(HttpStatus.CONFLICT, "이미 승인을 기다리는 신청이 있습니다."),
	API_REQUEST_CLOSED(HttpStatus.CONFLICT, "이미 처리되었거나 취소된 신청입니다."),
	LOGIN_ID_TAKEN(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다."),
	SCHOOL_CODE_NOT_FOUND(HttpStatus.NOT_FOUND, "학교 코드를 다시 확인해 주세요."),
	TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "학교 코드를 여러 번 틀려 잠시 제한되었습니다. 잠시 후 다시 시도해 주세요."),
	API_MINUTE_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "1분에 60번까지 호출할 수 있습니다. 잠시 후 다시 시도해 주세요."),
	API_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "하루에 10,000번까지 호출할 수 있습니다. 내일 다시 시도해 주세요."),
	ACCOUNT_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "로그인에 여러 번 실패해 잠시 제한되었습니다. 나중에 다시 시도하거나 관리자에게 문의해 주세요."),
	GITHUB_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "지금은 GitHub에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.");

	final HttpStatus status;

	final String message;

	ErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

}
