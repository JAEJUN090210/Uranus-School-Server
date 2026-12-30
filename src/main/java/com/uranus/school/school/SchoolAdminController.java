package com.uranus.school.school;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.uranus.school.account.AccountRequests;
import com.uranus.school.account.AccountService;
import com.uranus.school.account.AccountView;
import com.uranus.school.account.Role;
import com.uranus.school.auth.CurrentAccount;

/** 학교 관리자: 학교 코드와 교사 계정 관리. 대상 학교는 항상 로그인 정보에서 가져온다. */
@RestController
@RequestMapping("/api/v1/admin")
class SchoolAdminController {

	private final SchoolService schools;

	private final AccountService accounts;

	SchoolAdminController(SchoolService schools, AccountService accounts) {
		this.schools = schools;
		this.accounts = accounts;
	}

	@GetMapping("/school")
	School school(@AuthenticationPrincipal Jwt jwt) {
		return schools.get(CurrentAccount.from(jwt).schoolId());
	}

	@PostMapping("/school/code")
	School reissueCode(@AuthenticationPrincipal Jwt jwt) {
		return schools.reissueCode(CurrentAccount.from(jwt).schoolId());
	}

	@GetMapping("/teachers")
	List<AccountView> teachers(@AuthenticationPrincipal Jwt jwt) {
		return accounts.list(CurrentAccount.from(jwt).schoolId(), Role.TEACHER);
	}

	@PostMapping("/teachers")
	@ResponseStatus(HttpStatus.CREATED)
	AccountService.Issued createTeacher(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody AccountRequests.Create request) {
		return accounts.create(CurrentAccount.from(jwt).schoolId(), Role.TEACHER, request.loginId(), request.name());
	}

	@PostMapping("/teachers/{accountId}/password-reset")
	AccountService.Issued resetPassword(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId) {
		return accounts.resetPassword(CurrentAccount.from(jwt).schoolId(), Role.TEACHER, accountId);
	}

	@PutMapping("/teachers/{accountId}/active")
	AccountView setActive(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID accountId,
			@Valid @RequestBody AccountRequests.SetActive request) {
		return accounts.setActive(CurrentAccount.from(jwt).schoolId(), Role.TEACHER, accountId, request.active());
	}

}
