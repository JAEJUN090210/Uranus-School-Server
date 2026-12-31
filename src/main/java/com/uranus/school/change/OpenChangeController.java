package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import com.uranus.school.open.ApiPermission;
import com.uranus.school.open.OpenScope;
import com.uranus.school.viewing.Etags;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 외부 프로그램: 바뀐 수업. 사유는 따로 승인받은 키에만 보내고, 아니면 null로 보낸다. */
@RestController
@RequestMapping("/api/open/v1")
class OpenChangeController {

	private final OpenScope scope;

	private final SubstitutionService substitutions;

	private final SwapService swaps;

	private final MakeupService makeups;

	private final ClosureService closures;

	private final Etags etags;

	OpenChangeController(OpenScope scope, SubstitutionService substitutions, SwapService swaps, MakeupService makeups,
			ClosureService closures, Etags etags) {
		this.scope = scope;
		this.substitutions = substitutions;
		this.swaps = swaps;
		this.makeups = makeups;
		this.closures = closures;
		this.etags = etags;
	}

	@GetMapping("/substitutions")
	ResponseEntity<List<Substitution>> substitutions(@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return respond(() -> substitutions.list(from, to),
				item -> new Substitution(item.id(), item.blockId(), item.date(), item.period(), item.length(),
						item.classes(), item.lesson(), item.teacher(), item.substitute(), null));
	}

	@GetMapping("/swaps")
	ResponseEntity<List<Swap>> swaps(@RequestParam(required = false) LocalDate from) {
		return respond(() -> swaps.list(from), item -> new Swap(item.id(), item.status(), item.requester(), item.peer(),
				null, null, item.createdAt(), item.expiresAt()));
	}

	@GetMapping("/makeups")
	ResponseEntity<List<Makeup>> makeups(@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return respond(() -> makeups.list(from, to), item -> new Makeup(item.id(), item.date(), item.period(),
				item.length(), item.schoolClass(), item.lesson(), item.teacher(), item.room(), null));
	}

	@GetMapping("/closures")
	ResponseEntity<List<Closure>> closures(@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return respond(() -> closures.list(from, to), item -> new Closure(item.id(), item.date(), item.firstPeriod(),
				item.lastPeriod(), item.wholeSchool(), item.targets(), null));
	}

	private <T> ResponseEntity<List<T>> respond(Supplier<List<T>> list, UnaryOperator<T> withoutReason) {
		return etags.respond(scope.approved(ApiPermission.CHANGES, caller -> {
			List<T> items = list.get();
			return caller.has(ApiPermission.CHANGE_REASONS) ? items : items.stream().map(withoutReason).toList();
		}));
	}

}
