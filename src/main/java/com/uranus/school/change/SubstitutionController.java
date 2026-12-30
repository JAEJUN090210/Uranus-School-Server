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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 학교 관리자: 보강 배정. 교사: 자신과 관련된 보강 확인. */
@RestController
@RequestMapping("/api/v1")
class SubstitutionController {

	private final SchoolScope scope;

	private final SubstitutionService service;

	SubstitutionController(SchoolScope scope, SubstitutionService service) {
		this.scope = scope;
		this.service = service;
	}

	@GetMapping("/admin/substitutions")
	List<Substitution> list(@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return scope.call(() -> service.list(from, to));
	}

	@PostMapping("/admin/substitutions")
	@ResponseStatus(HttpStatus.CREATED)
	Substitution assign(@Valid @RequestBody Substitution.Input request) {
		return scope.call(() -> service.assign(request));
	}

	@PutMapping("/admin/substitutions/{id}")
	Substitution change(@PathVariable UUID id, @Valid @RequestBody Substitution.Change request) {
		return scope.call(() -> service.change(id, request));
	}

	@DeleteMapping("/admin/substitutions/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void cancel(@PathVariable UUID id) {
		scope.run(() -> service.cancel(id));
	}

	@GetMapping("/teacher/substitutions")
	List<Substitution> own(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return scope.call(() -> service.listOf(CurrentAccount.from(jwt).id(), from, to));
	}

}
