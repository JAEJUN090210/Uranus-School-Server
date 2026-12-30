package com.uranus.school.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

	private final AuthService auth;

	AuthController(AuthService auth) {
		this.auth = auth;
	}

	record Login(@Size(max = 20) String schoolCode,
			@NotBlank(message = "아이디를 입력해 주세요.") @Size(max = 50) String loginId,
			@NotBlank(message = "비밀번호를 입력해 주세요.") @Size(max = 200) String password) {
	}

	record Refresh(@NotBlank @Size(max = 200) String refreshToken) {
	}

	record ChangePassword(@NotBlank(message = "현재 비밀번호를 입력해 주세요.") @Size(max = 200) String currentPassword,
			@NotBlank(message = "새 비밀번호를 입력해 주세요.") @Size(max = 200) String newPassword) {
	}

	@PostMapping("/login")
	AuthService.Tokens login(@Valid @RequestBody Login request) {
		return auth.login(request.schoolCode(), request.loginId(), request.password());
	}

	@PostMapping("/refresh")
	AuthService.Tokens refresh(@Valid @RequestBody Refresh request) {
		return auth.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@Valid @RequestBody Refresh request) {
		auth.logout(request.refreshToken());
	}

	@GetMapping("/me")
	AuthService.Me me(@AuthenticationPrincipal Jwt jwt) {
		return auth.me(CurrentAccount.from(jwt));
	}

	@PostMapping("/password")
	AuthService.Tokens changePassword(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChangePassword request) {
		return auth.changePassword(CurrentAccount.from(jwt), request.currentPassword(), request.newPassword());
	}

}
