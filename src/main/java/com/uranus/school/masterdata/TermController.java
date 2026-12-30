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

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

/** 학교 관리자: 학기와 학기별 일과, 학급, 교사 조건, 수업. */
@RestController
@RequestMapping("/api/v1/admin/terms")
class TermController {

	private final SchoolScope scope;

	private final TermService service;

	private final TermRepository terms;

	private final LessonRepository lessons;

	private final TeacherRepository teachers;

	TermController(SchoolScope scope, TermService service, TermRepository terms, LessonRepository lessons,
			TeacherRepository teachers) {
		this.scope = scope;
		this.service = service;
		this.terms = terms;
		this.lessons = lessons;
		this.teachers = teachers;
	}

	@GetMapping
	List<Term> list() {
		return scope.call(terms::list);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Term create(@Valid @RequestBody Term.Input input) {
		return scope.call(() -> service.create(input));
	}

	@PutMapping("/{termId}")
	Term update(@PathVariable UUID termId, @Valid @RequestBody Term.Input input) {
		return scope.call(() -> service.update(termId, input));
	}

	@DeleteMapping("/{termId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID termId) {
		scope.run(() -> service.delete(termId));
	}

	@GetMapping("/{termId}/schedule")
	Schedule schedule(@PathVariable UUID termId) {
		return scope.call(() -> {
			service.requireTerm(termId);
			return terms.schedule(termId);
		});
	}

	@PutMapping("/{termId}/schedule")
	Schedule updateSchedule(@PathVariable UUID termId, @Valid @RequestBody Schedule schedule) {
		return scope.call(() -> {
			service.replaceSchedule(termId, schedule);
			return terms.schedule(termId);
		});
	}

	@GetMapping("/{termId}/classes")
	List<SchoolClass> classes(@PathVariable UUID termId) {
		return scope.call(() -> {
			service.requireTerm(termId);
			return terms.classes(termId);
		});
	}

	@PostMapping("/{termId}/classes")
	@ResponseStatus(HttpStatus.CREATED)
	SchoolClass createClass(@PathVariable UUID termId, @Valid @RequestBody SchoolClass.Input input) {
		return scope.call(() -> {
			service.lockTerm(termId);
			return terms.insertClass(termId, input);
		});
	}

	@PutMapping("/{termId}/classes/{classId}")
	SchoolClass updateClass(@PathVariable UUID termId, @PathVariable UUID classId,
			@Valid @RequestBody SchoolClass.Input input) {
		return scope.call(() -> {
			service.lockTerm(termId);
			return terms.updateClass(termId, classId, input).orElseThrow(TermController::notFound);
		});
	}

	@DeleteMapping("/{termId}/classes/{classId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteClass(@PathVariable UUID termId, @PathVariable UUID classId) {
		scope.run(() -> service.deleteClass(termId, classId));
	}

	@GetMapping("/{termId}/teacher-conditions")
	List<TeacherCondition> teacherConditions(@PathVariable UUID termId) {
		return scope.call(() -> {
			service.requireTerm(termId);
			return terms.teacherConditions(termId);
		});
	}

	@PutMapping("/{termId}/teacher-conditions/{teacherId}")
	TeacherCondition updateTeacherCondition(@PathVariable UUID termId, @PathVariable UUID teacherId,
			@Valid @RequestBody TeacherCondition.Input input) {
		return scope.call(() -> {
			service.lockTerm(termId);
			teachers.findForUpdate(teacherId).orElseThrow(TermController::notFound);
			TeacherCondition condition = new TeacherCondition(teacherId, input.maxDailyLessons(),
					input.maxConsecutiveLessons(), input.unavailable().stream().distinct().toList());
			terms.replaceTeacherCondition(termId, condition);
			return condition;
		});
	}

	@GetMapping("/{termId}/lessons")
	List<Lesson> lessons(@PathVariable UUID termId) {
		return scope.call(() -> {
			service.requireTerm(termId);
			return lessons.list(termId);
		});
	}

	@PostMapping("/{termId}/lessons")
	@ResponseStatus(HttpStatus.CREATED)
	Lesson createLesson(@PathVariable UUID termId, @Valid @RequestBody Lesson.Input input) {
		return scope.call(() -> service.createLesson(termId, input));
	}

	@PutMapping("/{termId}/lessons/{lessonId}")
	Lesson updateLesson(@PathVariable UUID termId, @PathVariable UUID lessonId,
			@Valid @RequestBody Lesson.Input input) {
		return scope.call(() -> service.updateLesson(termId, lessonId, input));
	}

	@DeleteMapping("/{termId}/lessons/{lessonId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteLesson(@PathVariable UUID termId, @PathVariable UUID lessonId) {
		scope.run(() -> {
			service.lockTerm(termId);
			if (!lessons.delete(termId, lessonId)) {
				throw notFound();
			}
		});
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
