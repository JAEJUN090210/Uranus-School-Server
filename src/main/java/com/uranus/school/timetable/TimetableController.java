package com.uranus.school.timetable;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.masterdata.SchoolScope;
import com.uranus.school.masterdata.Slot;

/** 학교 관리자: 시간표 자동 편성, 직접 수정, 공개. */
@RestController
@RequestMapping("/api/v1/admin")
class TimetableController {

	private static final int DEFAULT_MINUTES = 5;

	private final SchoolScope scope;

	private final TimetableService service;

	TimetableController(SchoolScope scope, TimetableService service) {
		this.scope = scope;
		this.service = service;
	}

	/** keepPinnedFrom을 지정하면 그 시간표에서 고정한 수업은 그대로 두고 나머지만 편성한다. */
	record Generate(@NotBlank(message = "시간표 이름을 입력해 주세요.") @Size(max = 50) String name,
			@Min(1) @Max(30) Integer minutes, @Valid Weights weights, UUID keepPinnedFrom) {

		int minutesOrDefault() {
			return minutes == null ? DEFAULT_MINUTES : minutes;
		}

		Weights weightsOrDefault() {
			return weights == null ? Weights.DEFAULT : weights;
		}

	}

	record Name(@NotBlank(message = "시간표 이름을 입력해 주세요.") @Size(max = 50) String name) {
	}

	/** slot이 null이면 시간표에서 빼 둔다. */
	record Move(@NotNull UUID blockId, @Valid Slot slot, @NotNull Boolean pinned) {
	}

	record Moves(@NotEmpty @Size(max = 20) List<@Valid @NotNull Move> moves) {
	}

	/** cancelChanges는 이전 시간표의 보강과 교체가 취소되는 것을 확인했다는 뜻이다. */
	record Publish(@NotNull(message = "적용 시작일을 선택해 주세요.") LocalDate effectiveFrom, Boolean cancelChanges) {
	}

	@GetMapping("/terms/{termId}/timetable-check")
	Precheck check(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID termId) {
		return scope.call(() -> service.precheck(schoolId(jwt), termId));
	}

	@GetMapping("/terms/{termId}/timetables")
	List<Timetable> list(@PathVariable UUID termId) {
		return scope.call(() -> service.list(termId));
	}

	@PostMapping("/terms/{termId}/timetables")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Timetable generate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID termId,
			@Valid @RequestBody Generate request) {
		return scope.call(() -> service.generate(schoolId(jwt), termId, request));
	}

	@GetMapping("/timetables/{id}")
	Timetable.Detail detail(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
		return scope.call(() -> service.detail(schoolId(jwt), id));
	}

	@GetMapping("/timetables/{id}/excel")
	ResponseEntity<byte[]> excel(@PathVariable UUID id) {
		return scope.call(() -> service.excel(id)).toResponse("시간표");
	}

	@PostMapping("/timetables/{id}/stop")
	Timetable stop(@PathVariable UUID id) {
		return scope.call(() -> service.stop(id));
	}

	@PutMapping("/timetables/{id}")
	Timetable rename(@PathVariable UUID id, @Valid @RequestBody Name request) {
		return scope.call(() -> service.rename(id, request.name()));
	}

	@PostMapping("/timetables/{id}/copy")
	@ResponseStatus(HttpStatus.CREATED)
	Timetable copy(@PathVariable UUID id, @Valid @RequestBody Name request) {
		return scope.call(() -> service.copy(id, request.name()));
	}

	@DeleteMapping("/timetables/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		scope.run(() -> service.delete(id));
	}

	/**
	 * 맞바꾸는 수업처럼 함께 옮길 수업을 모두 옮기거나 하나도 옮기지 않는다.
	 * 옮긴 뒤의 시간표 전체를 반환해 화면이 충돌을 바로 표시할 수 있게 한다.
	 */
	@PutMapping("/timetables/{id}/blocks")
	Timetable.Detail move(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@Valid @RequestBody Moves request) {
		return scope.call(() -> {
			service.move(id, request.moves());
			return service.detail(schoolId(jwt), id);
		});
	}

	@GetMapping("/timetables/{id}/blocks/{blockId}/options")
	List<TimetableChecker.Option> options(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
			@PathVariable UUID blockId) {
		return scope.call(() -> service.options(schoolId(jwt), id, blockId));
	}

	@PostMapping("/timetables/{id}/publication")
	Timetable publish(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody Publish request) {
		return scope.call(() -> service.publish(schoolId(jwt), id, request.effectiveFrom(),
				Boolean.TRUE.equals(request.cancelChanges())));
	}

	@DeleteMapping("/timetables/{id}/publication")
	Timetable unpublish(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean cancelChanges) {
		return scope.call(() -> service.unpublish(id, cancelChanges));
	}

	private static UUID schoolId(Jwt jwt) {
		return CurrentAccount.from(jwt).schoolId();
	}

}
