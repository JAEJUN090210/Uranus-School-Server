package com.uranus.school.viewing;

import java.util.function.Function;

import jakarta.servlet.http.HttpServletRequest;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.school.School;
import com.uranus.school.school.SchoolCodes;
import com.uranus.school.school.SchoolRepository;

import org.springframework.stereotype.Component;

/**
 * 학생은 로그인하지 않고 학교 코드로 조회한다. 코드가 접속 기록에 남지 않도록 주소가 아니라 헤더로 받는다.
 * 요청마다 확인하므로 코드를 바꾸면 예전 코드는 바로 막힌다.
 */
@Component
public class StudentAccess {

	public static final String SCHOOL_CODE = "X-School-Code";

	private final DatabaseScope scope;

	private final SchoolRepository schools;

	private final CodeAttempts attempts;

	StudentAccess(DatabaseScope scope, SchoolRepository schools, CodeAttempts attempts) {
		this.scope = scope;
		this.schools = schools;
		this.attempts = attempts;
	}

	/** 코드가 맞으면 그 학교의 범위에서 실행한다. */
	public <T> T inSchool(String input, HttpServletRequest request, Function<School, T> work) {
		School school = find(input, request);
		return scope.school(school.id(), () -> work.apply(school));
	}

	/** 코드가 맞는 학교를 찾는다. 틀린 코드는 접속한 주소마다 센다. */
	public School find(String input, HttpServletRequest request) {
		String code = SchoolCodes.normalize(input);
		String address = request.getRemoteAddr();
		if (attempts.isBlocked(address, code)) {
			throw new ApiException(ErrorCode.TOO_MANY_ATTEMPTS);
		}
		School school = scope.platform(() -> schools.findByCode(code)).orElse(null);
		if (school == null) {
			attempts.failed(address, code);
			throw new ApiException(ErrorCode.SCHOOL_CODE_NOT_FOUND);
		}
		attempts.succeeded(address, code);
		return school;
	}

}
