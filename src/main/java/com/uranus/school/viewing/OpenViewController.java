package com.uranus.school.viewing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.open.ApiPermission;
import com.uranus.school.open.OpenScope;
import com.uranus.school.school.SchoolRepository;
import com.uranus.school.school.SchoolSettings;
import com.uranus.school.viewing.ViewingRepository.Room;
import com.uranus.school.viewing.ViewingRepository.Teacher;
import com.uranus.school.viewing.WeekService.ClassName;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 외부 프로그램: 학교와 공개된 시간표. 학급 시간표는 승인받은 키에도 학생 앱과 같게 보낸다. */
@RestController
@RequestMapping("/api/open/v1")
class OpenViewController {

	private final OpenScope scope;

	private final SchoolRepository schools;

	private final ViewingRepository viewing;

	private final WeekService weeks;

	private final Etags etags;

	OpenViewController(OpenScope scope, SchoolRepository schools, ViewingRepository viewing, WeekService weeks,
			Etags etags) {
		this.scope = scope;
		this.schools = schools;
		this.viewing = viewing;
		this.weeks = weeks;
		this.etags = etags;
	}

	record SchoolView(String name, List<ClassName> classes) {
	}

	/** 교사와 교실의 시간표를 볼 때 쓰는 id. */
	record Directory(List<Teacher> teachers, List<Room> rooms) {
	}

	@GetMapping("/school")
	ResponseEntity<SchoolView> school() {
		return etags.respond(scope.likeStudents(caller -> new SchoolView(
				schools.findById(caller.schoolId()).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)).name(),
				weeks.classes())));
	}

	@GetMapping("/timetable")
	ResponseEntity<WeekTimetable> ofClass(@RequestParam int grade, @RequestParam int number,
			@RequestParam(required = false) LocalDate date) {
		return etags.respond(scope.likeStudents(caller -> {
			var visibility = schools.settings(caller.schoolId()).teacherNameVisibility();
			return weeks.week(new Target.OfClass(grade, number), date, false)
				.forStudents(names -> TeacherNames.forStudents(names, visibility));
		}));
	}

	@GetMapping("/directory")
	ResponseEntity<Directory> directory() {
		return etags.respond(scope.approved(ApiPermission.TIMETABLES,
				_ -> new Directory(viewing.teachers(), viewing.rooms())));
	}

	@GetMapping("/teachers/{id}/timetable")
	ResponseEntity<WeekTimetable> ofTeacher(@PathVariable UUID id, @RequestParam(required = false) LocalDate date) {
		return week(new Target.OfTeacher(id), date);
	}

	@GetMapping("/rooms/{id}/timetable")
	ResponseEntity<WeekTimetable> ofRoom(@PathVariable UUID id, @RequestParam(required = false) LocalDate date) {
		return week(new Target.OfRoom(id), date);
	}

	private ResponseEntity<WeekTimetable> week(Target target, LocalDate date) {
		return etags.respond(scope.approved(ApiPermission.TIMETABLES, caller -> {
			WeekTimetable week = weeks.week(target, date, true);
			return caller.has(ApiPermission.CHANGE_REASONS) ? week : week.withoutReasons();
		}));
	}

	@GetMapping("/settings")
	ResponseEntity<SchoolSettings> settings() {
		return etags
			.respond(scope.approved(ApiPermission.SETTINGS, caller -> schools.settings(caller.schoolId())));
	}

}
