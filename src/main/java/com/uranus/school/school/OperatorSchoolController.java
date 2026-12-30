package com.uranus.school.school;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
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

/** 서비스 운영자: 학교 등록과 학교 관리자 계정 발급. */
@RestController
@RequestMapping("/api/v1/operator/schools")
class OperatorSchoolController {

	private final SchoolService schools;

	private final AccountService accounts;

	OperatorSchoolController(SchoolService schools, AccountService accounts) {
		this.schools = schools;
		this.accounts = accounts;
	}

	record CreateSchool(@NotBlank(message = "학교 이름을 입력해 주세요.") @Size(max = 100,
			message = "학교 이름은 100자 이하여야 합니다.") String name) {
	}

	@GetMapping
	List<School> list() {
		return schools.list();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	School create(@Valid @RequestBody CreateSchool request) {
		return schools.create(request.name());
	}

	@GetMapping("/{schoolId}/admins")
	List<AccountView> admins(@PathVariable UUID schoolId) {
		return accounts.list(schoolId, Role.SCHOOL_ADMIN);
	}

	@PostMapping("/{schoolId}/admins")
	@ResponseStatus(HttpStatus.CREATED)
	AccountService.Issued createAdmin(@PathVariable UUID schoolId, @Valid @RequestBody AccountRequests.Create request) {
		return accounts.create(schoolId, Role.SCHOOL_ADMIN, request.loginId(), request.name());
	}

	@PostMapping("/{schoolId}/admins/{accountId}/password-reset")
	AccountService.Issued resetAdminPassword(@PathVariable UUID schoolId, @PathVariable UUID accountId) {
		return accounts.resetPassword(schoolId, Role.SCHOOL_ADMIN, accountId);
	}

	@PutMapping("/{schoolId}/admins/{accountId}/active")
	AccountView setAdminActive(@PathVariable UUID schoolId, @PathVariable UUID accountId,
			@Valid @RequestBody AccountRequests.SetActive request) {
		return accounts.setActive(schoolId, Role.SCHOOL_ADMIN, accountId, request.active());
	}

}
