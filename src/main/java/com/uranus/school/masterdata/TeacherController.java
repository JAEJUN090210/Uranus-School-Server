package com.uranus.school.masterdata;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.uranus.school.account.AccountRepository;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

/** 학교 관리자: 시간표에 넣을 교사. */
@RestController
@RequestMapping("/api/v1/admin/teachers")
class TeacherController {

	private final SchoolScope scope;

	private final TeacherRepository teachers;

	private final AccountRepository accounts;

	private final UsageRepository usages;

	TeacherController(SchoolScope scope, TeacherRepository teachers, AccountRepository accounts,
			UsageRepository usages) {
		this.scope = scope;
		this.teachers = teachers;
		this.accounts = accounts;
		this.usages = usages;
	}

	@GetMapping
	List<Teacher> list() {
		return scope.call(teachers::list);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Teacher create(@Valid @RequestBody Teacher.Input input) {
		return scope.call(() -> require(teachers.insert(input)));
	}

	/** 연결된 계정의 이름도 함께 바꾼다. */
	@PutMapping("/{id}")
	Teacher update(@PathVariable UUID id, @Valid @RequestBody Teacher.Input input) {
		return scope.call(() -> {
			Teacher teacher = require(id);
			teachers.update(id, input);
			if (teacher.accountId() != null) {
				accounts.updateName(teacher.accountId(), input.name().strip());
			}
			return require(id);
		});
	}

	@PutMapping("/{id}/account")
	Teacher linkAccount(@PathVariable UUID id, @RequestBody Teacher.AccountLink link) {
		return scope.call(() -> {
			require(id);
			teachers.linkAccount(id, link.accountId());
			return require(id);
		});
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		scope.run(() -> {
			require(id);
			usages.requireTeacherUnused(id);
			teachers.delete(id);
		});
	}

	private Teacher require(UUID id) {
		return teachers.findForUpdate(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

}
