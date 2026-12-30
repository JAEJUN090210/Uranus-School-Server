package com.uranus.school.notice;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.masterdata.SchoolScope;
import com.uranus.school.school.SchoolRepository;
import com.uranus.school.viewing.Etags;
import com.uranus.school.viewing.StudentAccess;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 학생: 우리 반 공지 조회. 교사와 관리자: 공지 조회와 작성. 관리자: 고정. */
@RestController
@RequestMapping("/api/v1")
class NoticeController {

	private final SchoolScope scope;

	private final StudentAccess access;

	private final SchoolRepository schools;

	private final NoticeService service;

	private final Etags etags;

	NoticeController(SchoolScope scope, StudentAccess access, SchoolRepository schools, NoticeService service,
			Etags etags) {
		this.scope = scope;
		this.access = access;
		this.schools = schools;
		this.service = service;
		this.etags = etags;
	}

	@GetMapping("/student/notices")
	ResponseEntity<List<Notice>> forStudents(@RequestHeader(StudentAccess.SCHOOL_CODE) String code,
			@RequestParam int grade, @RequestParam int number, HttpServletRequest request) {
		return etags.respond(access.inSchool(code, request, school -> service.listFor(grade, number,
				schools.settings(school.id()).teacherNameVisibility())));
	}

	@GetMapping("/teacher/notices")
	ResponseEntity<List<Notice>> list(@AuthenticationPrincipal Jwt jwt) {
		return etags.respond(scope.call(() -> service.list(CurrentAccount.from(jwt))));
	}

	@PostMapping("/teacher/notices")
	@ResponseStatus(HttpStatus.CREATED)
	Notice write(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Notice.Input request) {
		return scope.call(() -> service.write(CurrentAccount.from(jwt), request));
	}

	@PutMapping("/teacher/notices/{id}")
	Notice edit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Notice.Input request) {
		return scope.call(() -> service.edit(CurrentAccount.from(jwt), id, request));
	}

	@DeleteMapping("/teacher/notices/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		scope.run(() -> service.delete(CurrentAccount.from(jwt), id));
	}

	@PutMapping("/admin/notices/{id}/pin")
	Notice pin(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Notice.Pin request) {
		return scope.call(() -> service.pin(CurrentAccount.from(jwt), id, request.pinned()));
	}

}
