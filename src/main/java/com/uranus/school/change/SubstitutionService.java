package com.uranus.school.change;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.uranus.school.change.ChangeRepository.Target;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

import org.springframework.stereotype.Service;

/** 보강을 배정하고 바꾼다. 학교 범위에서 호출해야 한다. */
@Service
class SubstitutionService {

	private static final Clock CLOCK = Clock.system(ZoneId.of("Asia/Seoul"));

	private final ChangeRepository changes;

	SubstitutionService(ChangeRepository changes) {
		this.changes = changes;
	}

	Substitution assign(Substitution.Input input) {
		changes.lockTerm(input.date());
		Target target = requireUpcoming(input.blockId(), input.date());
		if (!changes.isOriginalTeacher(input.blockId(), input.teacherId())) {
			throw ApiException.invalid("이 수업의 담당 교사가 아닙니다.");
		}
		requireFree(input.substituteId(), target);
		return require(changes.insert(input, blankToNull(input.reason())));
	}

	Substitution change(UUID id, Substitution.Change change) {
		Target target = lock(id);
		Substitution current = require(id);
		if (current.teacher().id().equals(change.substituteId())) {
			throw ApiException.invalid("담당 교사에게 돌려주려면 보강을 취소해 주세요.");
		}
		if (!current.substitute().id().equals(change.substituteId())) {
			requireFree(change.substituteId(), target);
		}
		changes.update(id, change.substituteId(), blankToNull(change.reason()));
		return require(id);
	}

	void cancel(UUID id) {
		Target target = lock(id);
		// 빠진 교사가 그사이 같은 시간의 다른 수업을 맡았을 수 있다.
		requireNoLesson(require(id).teacher().id(), target);
		changes.delete(id);
	}

	private Target lock(UUID id) {
		LocalDate date = require(id).date();
		changes.lockTerm(date);
		return requireUpcoming(require(id).blockId(), date);
	}

	private Substitution require(UUID id) {
		return changes.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Target requireUpcoming(UUID blockId, LocalDate date) {
		Target target = changes.target(blockId, date).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!target.date().atTime(target.startsAt()).isAfter(LocalDateTime.now(CLOCK))) {
			throw new ApiException(ErrorCode.LESSON_STARTED);
		}
		return target;
	}

	private void requireFree(UUID teacherId, Target target) {
		if (!changes.isActive(teacherId)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		if (changes.isUnavailable(teacherId, target)) {
			throw new ApiException(ErrorCode.TEACHER_UNAVAILABLE);
		}
		requireNoLesson(teacherId, target);
	}

	private void requireNoLesson(UUID teacherId, Target target) {
		changes.lessonAtSameTime(teacherId, target).ifPresent(classes -> {
			throw ApiException.teacherBusy(classes);
		});
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}

	List<Substitution> list(LocalDate from, LocalDate to) {
		Range range = Range.of(from, to);
		return changes.list(range.from(), range.to());
	}

	List<Substitution> listOf(UUID accountId, LocalDate from, LocalDate to) {
		Range range = Range.of(from, to);
		return changes.listOf(accountId, range.from(), range.to());
	}

	/** 정하지 않으면 오늘부터 4주를 본다. */
	private record Range(LocalDate from, LocalDate to) {

		static Range of(LocalDate from, LocalDate to) {
			LocalDate start = from != null ? from : LocalDate.now(CLOCK);
			LocalDate end = to != null ? to : start.plusWeeks(4);
			if (end.isBefore(start) || end.isAfter(start.plusYears(1))) {
				throw ApiException.invalid("기간을 확인해 주세요. 한 번에 1년까지 볼 수 있습니다.");
			}
			return new Range(start, end);
		}

	}

}
