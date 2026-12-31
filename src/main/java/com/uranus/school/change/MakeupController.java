package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.masterdata.SchoolScope;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 학교 관리자: 보강 추가와 취소. 교사: 자신의 보강 확인. */
@RestController
@RequestMapping("/api/v1")
class MakeupController {

	private final SchoolScope scope;

	private final MakeupService service;

	MakeupController(SchoolScope scope, MakeupService service) {
		this.scope = scope;
		this.service = service;
	}

	@GetMapping("/admin/makeups")
	List<Makeup> list(@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return scope.call(() -> service.list(from, to));
	}

	@PostMapping("/admin/makeups")
	@ResponseStatus(HttpStatus.CREATED)
	Makeup add(@Valid @RequestBody Makeup.Input request) {
		return scope.call(() -> service.add(request));
	}

	@DeleteMapping("/admin/makeups/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void cancel(@PathVariable UUID id) {
		scope.run(() -> service.cancel(id));
	}

	@GetMapping("/teacher/makeups")
	List<Makeup> own(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return scope.call(() -> service.listOf(CurrentAccount.from(jwt).id(), from, to));
	}

}
