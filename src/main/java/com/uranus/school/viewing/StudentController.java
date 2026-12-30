package com.uranus.school.viewing;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;

import jakarta.servlet.http.HttpServletRequest;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.school.School;
import com.uranus.school.school.SchoolCodes;
import com.uranus.school.school.SchoolRepository;
import com.uranus.school.viewing.WeekService.ClassName;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 학생: 로그인하지 않고 학교 코드로 학급 시간표를 본다.
 * 코드가 접속 기록에 남지 않도록 주소가 아니라 헤더로 받는다. 요청마다 확인하므로 코드를 바꾸면 예전 코드는 바로 막힌다.
 */
@RestController
@RequestMapping("/api/v1/student")
class StudentController {

	static final String SCHOOL_CODE = "X-School-Code";

	private final DatabaseScope scope;

	private final SchoolRepository schools;

	private final WeekService weeks;

	private final CodeAttempts attempts;

	private final Etags etags;

	StudentController(DatabaseScope scope, SchoolRepository schools, WeekService weeks, CodeAttempts attempts,
			Etags etags) {
		this.scope = scope;
		this.schools = schools;
		this.weeks = weeks;
		this.attempts = attempts;
		this.etags = etags;
	}

	record SchoolView(String name, List<ClassName> classes) {
	}

	@GetMapping("/school")
	ResponseEntity<SchoolView> school(@RequestHeader(SCHOOL_CODE) String code, HttpServletRequest request) {
		return etags.respond(
				inSchool(code, request, school -> new SchoolView(school.name(), weeks.classes())));
	}

	@GetMapping("/timetable")
	ResponseEntity<WeekTimetable> timetable(@RequestHeader(SCHOOL_CODE) String code, @RequestParam int grade,
			@RequestParam int number, @RequestParam(required = false) LocalDate date, HttpServletRequest request) {
		return etags.respond(inSchool(code, request, school -> {
			var visibility = schools.settings(school.id()).teacherNameVisibility();
			return weeks.week(new Target.OfClass(grade, number), date, false)
				.mapTeachers(names -> TeacherNames.forStudents(names, visibility));
		}));
	}

	private <T> T inSchool(String input, HttpServletRequest request, Function<School, T> work) {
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
		return scope.school(school.id(), () -> work.apply(school));
	}

}
