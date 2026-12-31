package com.uranus.school.notice;

import java.util.List;

import com.uranus.school.open.OpenScope;
import com.uranus.school.school.SchoolRepository;
import com.uranus.school.viewing.Etags;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 외부 프로그램: 한 반의 학생이 보는 공지. */
@RestController
class OpenNoticeController {

	private final OpenScope scope;

	private final SchoolRepository schools;

	private final NoticeService service;

	private final Etags etags;

	OpenNoticeController(OpenScope scope, SchoolRepository schools, NoticeService service, Etags etags) {
		this.scope = scope;
		this.schools = schools;
		this.service = service;
		this.etags = etags;
	}

	@GetMapping("/api/open/v1/notices")
	ResponseEntity<List<Notice>> list(@RequestParam int grade, @RequestParam int number) {
		return etags.respond(scope.likeStudents(caller -> service.listFor(grade, number,
				schools.settings(caller.schoolId()).teacherNameVisibility())));
	}

}
