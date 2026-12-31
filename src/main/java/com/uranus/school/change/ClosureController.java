package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.masterdata.SchoolScope;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 학교 관리자: 휴일이나 다른 활동을 하는 시간의 수업 삭제. */
@RestController
@RequestMapping("/api/v1/admin/closures")
class ClosureController {

	private final SchoolScope scope;

	private final ClosureService service;

	ClosureController(SchoolScope scope, ClosureService service) {
		this.scope = scope;
		this.service = service;
	}

	@GetMapping
	List<Closure> list(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
		return scope.call(() -> service.list(from, to));
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Closure close(@Valid @RequestBody Closure.Input request) {
		return scope.call(() -> service.close(request));
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void reopen(@PathVariable UUID id) {
		scope.run(() -> service.reopen(id));
	}

}
