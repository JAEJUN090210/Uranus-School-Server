package com.uranus.school.developer;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.open.ApiPermission;
import com.uranus.school.school.School;
import com.uranus.school.viewing.StudentAccess;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 개발자 포털: GitHub 로그인과 자신의 API 키. */
@RestController
@RequestMapping("/api/v1/developer")
class DeveloperController {

	private final DeveloperAuthService auth;

	private final ApiKeyService service;

	private final ApiKeyRepository keys;

	private final ApiKeyUsageRepository usage;

	private final StudentAccess schools;

	private final DatabaseScope scope;

	DeveloperController(DeveloperAuthService auth, ApiKeyService service, ApiKeyRepository keys,
			ApiKeyUsageRepository usage, StudentAccess schools, DatabaseScope scope) {
		this.auth = auth;
		this.service = service;
		this.keys = keys;
		this.usage = usage;
		this.schools = schools;
		this.scope = scope;
	}

	record GithubApp(String clientId) {
	}

	record Login(@NotBlank @Size(max = 200) String code, @NotBlank @Size(max = 500) String redirectUri,
			@NotBlank @Size(max = 200) String codeVerifier) {
	}

	record Refresh(@NotBlank @Size(max = 200) String refreshToken) {
	}

	record CreateKey(@NotBlank(message = "학교 코드를 입력해 주세요.") @Size(max = 20) String schoolCode,
			@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 50, message = "이름은 50자 이하여야 합니다.") String name,
			@NotNull Set<@NotNull ApiPermission> permissions,
			@Size(max = 500, message = "용도는 500자 이하여야 합니다.") String purpose) {
	}

	record RequestPermissions(@NotNull Set<@NotNull ApiPermission> permissions,
			@Size(max = 500, message = "용도는 500자 이하여야 합니다.") String purpose) {
	}

	@GetMapping("/auth/github")
	GithubApp github() {
		return new GithubApp(auth.githubClientId());
	}

	@PostMapping("/auth/github")
	DeveloperAuthService.Tokens login(@Valid @RequestBody Login request) {
		return auth.login(request.code(), request.redirectUri(), request.codeVerifier());
	}

	@PostMapping("/auth/refresh")
	DeveloperAuthService.Tokens refresh(@Valid @RequestBody Refresh request) {
		return auth.refresh(request.refreshToken());
	}

	@PostMapping("/auth/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@Valid @RequestBody Refresh request) {
		auth.logout(request.refreshToken());
	}

	@GetMapping("/me")
	Developer me(@AuthenticationPrincipal Jwt jwt) {
		return auth.me(id(jwt));
	}

	@GetMapping("/keys")
	List<ApiKey> list(@AuthenticationPrincipal Jwt jwt) {
		return call(jwt, _ -> keys.findAll());
	}

	@PostMapping("/keys")
	@ResponseStatus(HttpStatus.CREATED)
	ApiKey.Issued create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateKey request,
			HttpServletRequest http) {
		School school = schools.find(request.schoolCode(), http);
		return call(jwt, developerId -> service.create(developerId, school.id(), request.name(), request.permissions(),
				request.purpose()));
	}

	/** 오늘까지 30일의 하루 호출 수. */
	@GetMapping("/keys/{id}/usage")
	List<ApiKeyUsageRepository.Day> usage(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return call(jwt, _ -> {
			keys.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			return usage.days(id);
		});
	}

	@PostMapping("/keys/{id}/secret")
	ApiKey.Issued reissue(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return call(jwt, developerId -> service.reissue(developerId, id));
	}

	@DeleteMapping("/keys/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		call(jwt, _ -> {
			service.delete(id);
			return null;
		});
	}

	@PostMapping("/keys/{id}/request")
	ApiKey request(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@Valid @RequestBody RequestPermissions request) {
		return call(jwt, developerId -> service.request(developerId, id, request.permissions(), request.purpose()));
	}

	@DeleteMapping("/keys/{id}/request")
	ApiKey withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return call(jwt, _ -> service.withdraw(id));
	}

	private <T> T call(Jwt jwt, Function<UUID, T> work) {
		UUID developerId = id(jwt);
		return scope.developer(developerId, () -> work.apply(developerId));
	}

	private static UUID id(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}

}
