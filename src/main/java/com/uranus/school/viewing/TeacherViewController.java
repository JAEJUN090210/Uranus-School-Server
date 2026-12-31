package com.uranus.school.viewing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.masterdata.SchoolScope;
import com.uranus.school.viewing.ViewingRepository.Room;
import com.uranus.school.viewing.ViewingRepository.Subject;
import com.uranus.school.viewing.ViewingRepository.Teacher;
import com.uranus.school.viewing.WeekService.ClassName;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 교사와 학교 관리자: 같은 학교의 공개된 시간표를 본인, 학급, 다른 교사, 교실별로 본다. */
@RestController
@RequestMapping("/api/v1/teacher")
class TeacherViewController {

	private final SchoolScope scope;

	private final ViewingRepository viewing;

	private final WeekService weeks;

	private final Etags etags;

	TeacherViewController(SchoolScope scope, ViewingRepository viewing, WeekService weeks, Etags etags) {
		this.scope = scope;
		this.viewing = viewing;
		this.weeks = weeks;
		this.etags = etags;
	}

	/**
	 * 시간표를 볼 수 있는 대상과 보강을 신청할 때 고를 과목.
	 *
	 * @param teacherId 로그인한 사람의 교사 자료. 수업을 맡지 않은 학교 관리자면 null이다.
	 */
	record Directory(UUID teacherId, List<ClassName> classes, List<Teacher> teachers, List<Room> rooms,
			List<Subject> subjects) {
	}

	@GetMapping("/directory")
	ResponseEntity<Directory> directory(@AuthenticationPrincipal Jwt jwt) {
		return etags.respond(scope.call(() -> new Directory(viewing.teacherOf(CurrentAccount.from(jwt).id()).orElse(null),
				weeks.classes(), viewing.teachers(), viewing.rooms(), viewing.subjects())));
	}

	/** 대상을 정하지 않으면 본인의 시간표를 보여준다. */
	@GetMapping("/timetable")
	ResponseEntity<WeekTimetable> timetable(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) Integer grade, @RequestParam(required = false) Integer number,
			@RequestParam(required = false) UUID teacherId, @RequestParam(required = false) UUID roomId,
			@RequestParam(required = false) LocalDate date) {
		if ((grade == null) != (number == null)
				|| Stream.of(grade, teacherId, roomId).filter(value -> value != null).count() > 1) {
			throw ApiException.invalid("학급, 교사, 교실 중 하나만 골라 주세요.");
		}
		return etags.respond(scope.call(() -> {
			Target target;
			if (grade != null) {
				target = new Target.OfClass(grade, number);
			}
			else if (roomId != null) {
				target = new Target.OfRoom(roomId);
			}
			else {
				target = new Target.OfTeacher(teacherId != null ? teacherId
						: viewing.teacherOf(CurrentAccount.from(jwt).id())
							.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND)));
			}
			return weeks.week(target, date, true);
		}));
	}

}
