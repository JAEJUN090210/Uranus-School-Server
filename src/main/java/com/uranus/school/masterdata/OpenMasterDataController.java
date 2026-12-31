package com.uranus.school.masterdata;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import com.uranus.school.open.ApiPermission;
import com.uranus.school.open.OpenScope;
import com.uranus.school.viewing.Etags;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 외부 프로그램: 기초 자료. */
@RestController
@RequestMapping("/api/open/v1")
class OpenMasterDataController {

	private final OpenScope scope;

	private final SubjectRepository subjects;

	private final RoomRepository rooms;

	private final TeacherRepository teachers;

	private final TermRepository terms;

	private final TermService service;

	private final LessonRepository lessons;

	private final Etags etags;

	OpenMasterDataController(OpenScope scope, SubjectRepository subjects, RoomRepository rooms,
			TeacherRepository teachers, TermRepository terms, TermService service, LessonRepository lessons,
			Etags etags) {
		this.scope = scope;
		this.subjects = subjects;
		this.rooms = rooms;
		this.teachers = teachers;
		this.terms = terms;
		this.service = service;
		this.lessons = lessons;
		this.etags = etags;
	}

	/** 계정은 API로 열지 않으므로 연결된 계정을 뺀다. */
	record OpenTeacher(UUID id, String name, String label, boolean active, List<UUID> subjectIds) {
	}

	@GetMapping("/subjects")
	ResponseEntity<List<Subject>> subjects() {
		return respond(subjects::list);
	}

	@GetMapping("/rooms")
	ResponseEntity<List<Room>> rooms() {
		return respond(rooms::list);
	}

	@GetMapping("/teachers")
	ResponseEntity<List<OpenTeacher>> teachers() {
		return respond(() -> teachers.list()
			.stream()
			.map(item -> new OpenTeacher(item.id(), item.name(), item.label(), item.active(), item.subjectIds()))
			.toList());
	}

	@GetMapping("/terms")
	ResponseEntity<List<Term>> terms() {
		return respond(terms::list);
	}

	@GetMapping("/terms/{termId}/schedule")
	ResponseEntity<Schedule> schedule(@PathVariable UUID termId) {
		return ofTerm(termId, () -> terms.schedule(termId));
	}

	@GetMapping("/terms/{termId}/classes")
	ResponseEntity<List<SchoolClass>> classes(@PathVariable UUID termId) {
		return ofTerm(termId, () -> terms.classes(termId));
	}

	@GetMapping("/terms/{termId}/teacher-conditions")
	ResponseEntity<List<TeacherCondition>> teacherConditions(@PathVariable UUID termId) {
		return ofTerm(termId, () -> terms.teacherConditions(termId));
	}

	@GetMapping("/terms/{termId}/lessons")
	ResponseEntity<List<Lesson>> lessons(@PathVariable UUID termId) {
		return ofTerm(termId, () -> lessons.list(termId));
	}

	private <T> ResponseEntity<T> ofTerm(UUID termId, Supplier<T> work) {
		return respond(() -> {
			service.requireTerm(termId);
			return work.get();
		});
	}

	private <T> ResponseEntity<T> respond(Supplier<T> work) {
		return etags.respond(scope.approved(ApiPermission.MASTER_DATA, _ -> work.get()));
	}

}
