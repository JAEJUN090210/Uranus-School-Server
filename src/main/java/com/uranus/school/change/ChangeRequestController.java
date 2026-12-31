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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 교사: 대강과 보강의 신청, 대신할 교사의 답. 학교 관리자: 승인과 반려. */
@RestController
@RequestMapping("/api/v1")
class ChangeRequestController {

	private final SchoolScope scope;

	private final ChangeRequestService service;

	ChangeRequestController(SchoolScope scope, ChangeRequestService service) {
		this.scope = scope;
		this.service = service;
	}

	@GetMapping("/teacher/requests")
	List<ChangeRequest> own(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) LocalDate from) {
		return scope.call(() -> service.listOf(accountId(jwt), from));
	}

	@PostMapping("/teacher/requests/substitution")
	@ResponseStatus(HttpStatus.CREATED)
	ChangeRequest requestSubstitution(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody ChangeRequest.SubstitutionInput request) {
		return scope.call(() -> service.request(accountId(jwt), request));
	}

	@PostMapping("/teacher/requests/makeup")
	@ResponseStatus(HttpStatus.CREATED)
	ChangeRequest requestMakeup(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody ChangeRequest.MakeupInput request) {
		return scope.call(() -> service.request(accountId(jwt), request));
	}

	@PostMapping("/teacher/requests/{id}/acceptance")
	ChangeRequest accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return scope.call(() -> service.accept(accountId(jwt), id));
	}

	@PostMapping("/teacher/requests/{id}/rejection")
	ChangeRequest reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@Valid @RequestBody Swap.Note request) {
		return scope.call(() -> service.reject(accountId(jwt), id, request.note()));
	}

	@PostMapping("/teacher/requests/{id}/withdrawal")
	ChangeRequest withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return scope.call(() -> service.withdraw(accountId(jwt), id));
	}

	@GetMapping("/admin/requests")
	List<ChangeRequest> list(@RequestParam(required = false) LocalDate from) {
		return scope.call(() -> service.list(from));
	}

	@PostMapping("/admin/requests/{id}/approval")
	ChangeRequest approve(@PathVariable UUID id) {
		return scope.call(() -> service.approve(id));
	}

	@PostMapping("/admin/requests/{id}/return")
	ChangeRequest giveBack(@PathVariable UUID id, @Valid @RequestBody Swap.Note request) {
		return scope.call(() -> service.giveBack(id, request.note()));
	}

	private static UUID accountId(Jwt jwt) {
		return CurrentAccount.from(jwt).id();
	}

}
