package com.uranus.school.account;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.uranus.school.auth.CurrentAccount;

/** 학교 관리자: 교사 계정을 엑셀로 한 번에 발급한다. */
@RestController
@RequestMapping("/api/v1/admin/accounts/excel")
class AccountExcelController {

	private final AccountExcel accounts;

	AccountExcelController(AccountExcel accounts) {
		this.accounts = accounts;
	}

	@GetMapping
	ResponseEntity<byte[]> template(@AuthenticationPrincipal Jwt jwt) {
		return accounts.template(CurrentAccount.from(jwt).schoolId()).toResponse("교사 계정 발급");
	}

	/** 임시 비밀번호가 담긴 파일을 응답으로 한 번만 보낸다. */
	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	ResponseEntity<byte[]> issue(@AuthenticationPrincipal Jwt jwt, @RequestPart("file") MultipartFile file) {
		return accounts.issue(CurrentAccount.from(jwt).schoolId(), file).toResponse("교사 임시 비밀번호");
	}

}
