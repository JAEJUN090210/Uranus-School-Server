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

/** 교사: 수업 교체 요청과 답. 학교 관리자: 최종 승인과 되돌리기. */
@RestController
@RequestMapping("/api/v1")
class SwapController {

	private final SchoolScope scope;

	private final SwapService service;

	SwapController(SchoolScope scope, SwapService service) {
		this.scope = scope;
		this.service = service;
	}

	@GetMapping("/teacher/swaps")
	List<Swap> own(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) LocalDate from) {
		return scope.call(() -> service.listOf(accountId(jwt), from));
	}

	/** 고른 수업과 바꿀 수 있는 수업. */
	@GetMapping("/teacher/swaps/options")
	List<Swap.Option> options(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID blockId,
			@RequestParam LocalDate date) {
		return scope.call(() -> service.options(accountId(jwt), blockId, date));
	}

	@PostMapping("/teacher/swaps")
	@ResponseStatus(HttpStatus.CREATED)
	Swap request(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Swap.Input request) {
		return scope.call(() -> service.request(accountId(jwt), request));
	}

	@PostMapping("/teacher/swaps/{id}/acceptance")
	Swap accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		CurrentAccount account = CurrentAccount.from(jwt);
		return scope.call(() -> service.accept(account.schoolId(), account.id(), id));
	}

	@PostMapping("/teacher/swaps/{id}/rejection")
	Swap reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Swap.Note request) {
		return scope.call(() -> service.reject(accountId(jwt), id, request.note()));
	}

	@PostMapping("/teacher/swaps/{id}/withdrawal")
	Swap withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return scope.call(() -> service.withdraw(accountId(jwt), id));
	}

	@GetMapping("/admin/swaps")
	List<Swap> list(@RequestParam(required = false) LocalDate from) {
		return scope.call(() -> service.list(from));
	}

	@PostMapping("/admin/swaps/{id}/approval")
	Swap approve(@PathVariable UUID id) {
		return scope.call(() -> service.approve(id));
	}

	@PostMapping("/admin/swaps/{id}/return")
	Swap giveBack(@PathVariable UUID id, @Valid @RequestBody Swap.Note request) {
		return scope.call(() -> service.giveBack(id, request.note()));
	}

	@PostMapping("/admin/swaps/{id}/cancellation")
	Swap undo(@PathVariable UUID id, @Valid @RequestBody Swap.Note request) {
		return scope.call(() -> service.undo(id, request.note()));
	}

	private static UUID accountId(Jwt jwt) {
		return CurrentAccount.from(jwt).id();
	}

}
