package com.uranus.school.developer;

import java.util.List;
import java.util.UUID;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.masterdata.SchoolScope;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 학교 관리자: 우리 학교의 자료를 쓰겠다는 API 키의 승인과 중지. */
@RestController
@RequestMapping("/api/v1/admin")
class SchoolApiKeyController {

	private final SchoolScope scope;

	private final ApiKeyService service;

	private final ApiKeyRepository keys;

	SchoolApiKeyController(SchoolScope scope, ApiKeyService service, ApiKeyRepository keys) {
		this.scope = scope;
		this.service = service;
		this.keys = keys;
	}

	/** 이유는 적지 않아도 된다. */
	record Reason(@Size(max = 200, message = "이유는 200자 이하여야 합니다.") String reason) {
	}

	@GetMapping("/api-keys")
	List<ApiKey> list() {
		return scope.call(keys::findRequested);
	}

	@PostMapping("/api-key-requests/{id}/approval")
	ApiKey approve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return scope.call(() -> service.approve(id, CurrentAccount.from(jwt).id()));
	}

	@PostMapping("/api-key-requests/{id}/rejection")
	ApiKey reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Reason request) {
		return scope.call(() -> service.reject(id, CurrentAccount.from(jwt).id(), request.reason()));
	}

	@PostMapping("/api-keys/{id}/stop")
	ApiKey stop(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return scope.call(() -> service.stopBySchool(id, request.reason()));
	}

	@DeleteMapping("/api-keys/{id}/stop")
	ApiKey resume(@PathVariable UUID id) {
		return scope.call(() -> service.resumeBySchool(id));
	}

}
