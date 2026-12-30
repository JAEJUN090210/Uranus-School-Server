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

/** 학교 관리자: 과목과 교실. 학기가 바뀌어도 그대로 쓴다. */
@RestController
@RequestMapping("/api/v1/admin")
class SubjectRoomController {

	private final SchoolScope scope;

	private final SubjectRepository subjects;

	private final RoomRepository rooms;

	private final UsageRepository usages;

	SubjectRoomController(SchoolScope scope, SubjectRepository subjects, RoomRepository rooms,
			UsageRepository usages) {
		this.scope = scope;
		this.subjects = subjects;
		this.rooms = rooms;
		this.usages = usages;
	}

	@GetMapping("/subjects")
	List<Subject> subjects() {
		return scope.call(subjects::list);
	}

	@PostMapping("/subjects")
	@ResponseStatus(HttpStatus.CREATED)
	Subject createSubject(@Valid @RequestBody Subject.Input input) {
		return scope.call(() -> subjects.insert(input));
	}

	@PutMapping("/subjects/{id}")
	Subject updateSubject(@PathVariable UUID id, @Valid @RequestBody Subject.Input input) {
		return scope.call(() -> subjects.update(id, input)).orElseThrow(SubjectRoomController::notFound);
	}

	@DeleteMapping("/subjects/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteSubject(@PathVariable UUID id) {
		scope.run(() -> {
			usages.requireSubjectUnused(id);
			if (!subjects.delete(id)) {
				throw notFound();
			}
		});
	}

	@GetMapping("/rooms")
	List<Room> rooms() {
		return scope.call(rooms::list);
	}

	@PostMapping("/rooms")
	@ResponseStatus(HttpStatus.CREATED)
	Room createRoom(@Valid @RequestBody Room.Input input) {
		return scope.call(() -> rooms.insert(input));
	}

	@PutMapping("/rooms/{id}")
	Room updateRoom(@PathVariable UUID id, @Valid @RequestBody Room.Input input) {
		return scope.call(() -> rooms.update(id, input)).orElseThrow(SubjectRoomController::notFound);
	}

	@DeleteMapping("/rooms/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteRoom(@PathVariable UUID id) {
		scope.run(() -> {
			usages.requireRoomUnused(id);
			if (!rooms.delete(id)) {
				throw notFound();
			}
		});
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
