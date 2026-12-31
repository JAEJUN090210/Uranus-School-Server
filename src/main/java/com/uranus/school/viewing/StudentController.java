package com.uranus.school.viewing;

import java.time.LocalDate;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import com.uranus.school.school.SchoolRepository;
import com.uranus.school.viewing.WeekService.ClassName;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 학생: 학교 코드로 학급 시간표를 본다. */
@RestController
@RequestMapping("/api/v1/student")
class StudentController {

	private final StudentAccess access;

	private final SchoolRepository schools;

	private final WeekService weeks;

	private final Etags etags;

	StudentController(StudentAccess access, SchoolRepository schools, WeekService weeks, Etags etags) {
		this.access = access;
		this.schools = schools;
		this.weeks = weeks;
		this.etags = etags;
	}

	record SchoolView(String name, List<ClassName> classes) {
	}

	@GetMapping("/school")
	ResponseEntity<SchoolView> school(@RequestHeader(StudentAccess.SCHOOL_CODE) String code,
			HttpServletRequest request) {
		return etags.respond(
				access.inSchool(code, request, school -> new SchoolView(school.name(), weeks.classes())));
	}

	@GetMapping("/timetable")
	ResponseEntity<WeekTimetable> timetable(@RequestHeader(StudentAccess.SCHOOL_CODE) String code,
			@RequestParam int grade, @RequestParam int number, @RequestParam(required = false) LocalDate date,
			HttpServletRequest request) {
		return etags.respond(access.inSchool(code, request, school -> {
			var visibility = schools.settings(school.id()).teacherNameVisibility();
			return weeks.week(new Target.OfClass(grade, number), date, false)
				.forStudents(names -> TeacherNames.forStudents(names, visibility));
		}));
	}

}
