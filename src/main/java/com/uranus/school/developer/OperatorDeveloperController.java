package com.uranus.school.developer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 서비스 운영자: 개발자와 API 키의 확인과 제한. */
@RestController
@RequestMapping("/api/v1/operator")
class OperatorDeveloperController {

	private final DatabaseScope scope;

	private final DeveloperRepository developers;

	private final ApiKeyRepository keys;

	private final ApiKeyService service;

	OperatorDeveloperController(DatabaseScope scope, DeveloperRepository developers, ApiKeyRepository keys,
			ApiKeyService service) {
		this.scope = scope;
		this.developers = developers;
		this.keys = keys;
		this.service = service;
	}

	record DeveloperWithKeys(Developer developer, List<ApiKey> keys) {
	}

	/** 개발자가 무엇을 고쳐야 하는지 알 수 있게 이유를 반드시 적는다. */
	record Reason(@NotBlank(message = "이유를 입력해 주세요.") @Size(max = 200,
			message = "이유는 200자 이하여야 합니다.") String reason) {
	}

	@GetMapping("/developers")
	List<DeveloperWithKeys> list() {
		return scope.platform(() -> {
			Map<UUID, List<ApiKey>> byDeveloper = keys.findAll()
				.stream()
				.collect(Collectors.groupingBy(key -> key.developer().id()));
			return developers.findAll()
				.stream()
				.map(developer -> new DeveloperWithKeys(developer,
						byDeveloper.getOrDefault(developer.id(), List.of())))
				.toList();
		});
	}

	@PostMapping("/developers/{id}/block")
	Developer block(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return setBlock(id, request.reason().strip());
	}

	@DeleteMapping("/developers/{id}/block")
	Developer unblock(@PathVariable UUID id) {
		return setBlock(id, null);
	}

	private Developer setBlock(UUID id, String reason) {
		return scope.platform(() -> {
			developers.setBlock(id, reason);
			return developers.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		});
	}

	@PostMapping("/api-keys/{id}/stop")
	ApiKey stop(@PathVariable UUID id, @Valid @RequestBody Reason request) {
		return scope.platform(() -> service.stopByOperator(id, request.reason()));
	}

	@DeleteMapping("/api-keys/{id}/stop")
	ApiKey resume(@PathVariable UUID id) {
		return scope.platform(() -> service.resumeByOperator(id));
	}

}
