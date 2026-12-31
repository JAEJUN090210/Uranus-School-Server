package com.uranus.school.timetable;

import java.util.List;
import java.util.UUID;

import com.uranus.school.open.ApiPermission;
import com.uranus.school.open.OpenScope;
import com.uranus.school.viewing.Etags;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 외부 프로그램: 공개하기 전의 초안을 포함한 모든 시간표. */
@RestController
@RequestMapping("/api/open/v1")
class OpenTimetableController {

	private final OpenScope scope;

	private final TimetableService service;

	private final Etags etags;

	OpenTimetableController(OpenScope scope, TimetableService service, Etags etags) {
		this.scope = scope;
		this.service = service;
		this.etags = etags;
	}

	@GetMapping("/terms/{termId}/timetables")
	ResponseEntity<List<Timetable>> list(@PathVariable UUID termId) {
		return etags.respond(scope.approved(ApiPermission.DRAFTS, _ -> service.list(termId)));
	}

	@GetMapping("/timetables/{id}")
	ResponseEntity<Timetable.Detail> detail(@PathVariable UUID id) {
		return etags
			.respond(scope.approved(ApiPermission.DRAFTS, caller -> service.detail(caller.schoolId(), id)));
	}

}
