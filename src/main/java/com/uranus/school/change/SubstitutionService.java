package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

import org.springframework.stereotype.Service;

/** 보강을 배정하고 바꾼다. 학교 범위에서 호출해야 한다. */
@Service
class SubstitutionService {

	private final SubstitutionRepository substitutions;

	private final DayPlanRepository plans;

	SubstitutionService(SubstitutionRepository substitutions, DayPlanRepository plans) {
		this.substitutions = substitutions;
		this.plans = plans;
	}

	Substitution assign(Substitution.Input input) {
		plans.lockTerm(input.date());
		DayPlan plan = plans.dayOf(input.blockId(), input.date());
		Placed lesson = requireUpcoming(plan, input.blockId(), input.date());
		if (!lesson.originalTeachers().contains(input.teacherId())) {
			throw ApiException.invalid("이 수업의 담당 교사가 아닙니다.");
		}
		requireFree(plan, input.substituteId(), lesson);
		return require(substitutions.insert(input, blankToNull(input.reason())));
	}

	Substitution change(UUID id, Substitution.Change change) {
		var key = lock(id);
		DayPlan plan = plans.dayOf(key.blockId(), key.date());
		Placed lesson = requireUpcoming(plan, key.blockId(), key.date());
		Substitution current = require(id);
		if (current.teacher().id().equals(change.substituteId())) {
			throw ApiException.invalid("담당 교사에게 돌려주려면 보강을 취소해 주세요.");
		}
		if (!current.substitute().id().equals(change.substituteId())) {
			requireFree(plan, change.substituteId(), lesson);
		}
		substitutions.update(id, change.substituteId(), blankToNull(change.reason()));
		return require(id);
	}

	void cancel(UUID id) {
		var key = lock(id);
		DayPlan plan = plans.dayOf(key.blockId(), key.date());
		Placed lesson = requireUpcoming(plan, key.blockId(), key.date());
		// 빠진 교사가 그사이 같은 시간의 다른 수업을 맡았을 수 있다.
		requireNoLesson(plan, require(id).teacher().id(), lesson);
		substitutions.delete(id);
	}

	private SubstitutionRepository.Key lock(UUID id) {
		plans.lockTerm(requireKey(id).date());
		return requireKey(id);
	}

	private SubstitutionRepository.Key requireKey(UUID id) {
		return substitutions.key(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Substitution require(UUID id) {
		return substitutions.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static Placed requireUpcoming(DayPlan plan, UUID blockId, LocalDate date) {
		Placed lesson = plan.find(blockId, date).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		ChangeClock.requireUpcoming(lesson);
		return lesson;
	}

	private void requireFree(DayPlan plan, UUID teacherId, Placed lesson) {
		if (!substitutions.isActive(teacherId)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		if (plan.isUnavailable(teacherId, lesson)) {
			throw new ApiException(ErrorCode.TEACHER_UNAVAILABLE);
		}
		requireNoLesson(plan, teacherId, lesson);
	}

	private static void requireNoLesson(DayPlan plan, UUID teacherId, Placed lesson) {
		plan.lessonOf(teacherId, lesson).ifPresent(other -> {
			throw ApiException.teacherBusy(String.join(", ", other.classes()));
		});
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}

	List<Substitution> list(LocalDate from, LocalDate to) {
		Range range = Range.of(from, to);
		return substitutions.list(range.from(), range.to());
	}

	List<Substitution> listOf(UUID accountId, LocalDate from, LocalDate to) {
		Range range = Range.of(from, to);
		return substitutions.listOf(accountId, range.from(), range.to());
	}

	/** 정하지 않으면 오늘부터 4주를 본다. */
	private record Range(LocalDate from, LocalDate to) {

		static Range of(LocalDate from, LocalDate to) {
			LocalDate start = from != null ? from : ChangeClock.today();
			LocalDate end = to != null ? to : start.plusWeeks(4);
			if (end.isBefore(start) || end.isAfter(start.plusYears(1))) {
				throw ApiException.invalid("기간을 확인해 주세요. 한 번에 1년까지 볼 수 있습니다.");
			}
			return new Range(start, end);
		}

	}

}
