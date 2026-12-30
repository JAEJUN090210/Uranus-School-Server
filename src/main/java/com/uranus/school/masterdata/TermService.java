package com.uranus.school.masterdata;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.masterdata.Lesson.FixedSlot;
import com.uranus.school.masterdata.Lesson.SectionInput;
import com.uranus.school.masterdata.Schedule.GradeDays;
import com.uranus.school.masterdata.Schedule.Period;

/** 학기 자료의 규칙을 검사하고 저장한다. DatabaseScope 안에서 호출해야 한다. */
@Service
class TermService {

	private static final int MAX_PERIODS = 10;

	private final TermRepository terms;

	private final LessonRepository lessons;

	private final UsageRepository usages;

	TermService(TermRepository terms, LessonRepository lessons, UsageRepository usages) {
		this.terms = terms;
		this.lessons = lessons;
		this.usages = usages;
	}

	Term create(Term.Input input) {
		requireValidDates(input);
		UUID sourceId = input.copyFromTermId();
		if (sourceId != null) {
			requireTerm(sourceId);
		}
		Term term = terms.insert(input);
		if (sourceId != null) {
			copy(sourceId, term.id());
		}
		return term;
	}

	Term update(UUID id, Term.Input input) {
		requireValidDates(input);
		lockTerm(id);
		return terms.update(id, input);
	}

	void delete(UUID id) {
		lockTerm(id);
		usages.requireTermUnused(id);
		terms.delete(id);
	}

	void requireTerm(UUID id) {
		if (terms.find(id).isEmpty()) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	void lockTerm(UUID id) {
		if (terms.findForUpdate(id).isEmpty()) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	void replaceSchedule(UUID termId, Schedule schedule) {
		lockTerm(termId);
		Period previous = null;
		for (Period period : schedule.periods()) {
			if (!period.startsAt().isBefore(period.endsAt())
					|| previous != null && period.startsAt().isBefore(previous.endsAt())) {
				throw ApiException.invalid("교시 시각이 겹치거나 순서가 맞지 않습니다.");
			}
			previous = period;
		}
		Set<Integer> grades = new HashSet<>();
		for (GradeDays grade : schedule.grades()) {
			if (!grades.add(grade.grade())) {
				throw ApiException.invalid("같은 학년이 두 번 입력되었습니다.");
			}
			if (grade.periodsByDay().stream().anyMatch(count -> count > schedule.periods().size())) {
				throw ApiException.invalid("학년별 교시 수가 등록한 교시보다 많습니다.");
			}
		}
		terms.replaceSchedule(termId, schedule);
	}

	void deleteClass(UUID termId, UUID classId) {
		lockTerm(termId);
		usages.requireClassUnused(classId);
		if (!terms.deleteClass(termId, classId)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	Lesson createLesson(UUID termId, Lesson.Input input) {
		lockTerm(termId);
		validate(termId, input);
		return lessons.find(lessons.insert(termId, input)).orElseThrow();
	}

	Lesson updateLesson(UUID termId, UUID id, Lesson.Input input) {
		lockTerm(termId);
		validate(termId, input);
		if (!lessons.update(termId, id, input)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		return lessons.find(id).orElseThrow();
	}

	private static void requireValidDates(Term.Input input) {
		if (!input.startsOn().isBefore(input.endsOn())) {
			throw ApiException.invalid("종료일은 시작일보다 뒤여야 합니다.");
		}
	}

	/** 저장하기 전에 수업의 규칙을 검사한다. */
	void validate(UUID termId, Lesson.Input input) {
		if ((input.classIds().size() > 1 || input.sections().size() > 1)
				&& (input.name() == null || input.name().isBlank())) {
			throw ApiException.invalid("이동수업 묶음의 이름을 입력해 주세요.");
		}
		if (hasDuplicates(input.classIds())) {
			throw ApiException.invalid("같은 학급을 두 번 선택했습니다.");
		}
		if (hasDuplicates(input.sections().stream().flatMap(section -> section.teacherIds().stream()).toList())) {
			throw ApiException.invalid("같은 시간에 한 교사가 두 번 배정되었습니다.");
		}
		if (hasDuplicates(
				input.sections().stream().map(SectionInput::roomId).filter(room -> room != null).toList())) {
			throw ApiException.invalid("같은 시간에 한 교실이 두 번 배정되었습니다.");
		}
		validateFixedSlots(termId, input);
	}

	private void validateFixedSlots(UUID termId, Lesson.Input input) {
		if (input.fixedSlots().isEmpty()) {
			return;
		}
		Map<Integer, List<Integer>> periodsByGrade = new HashMap<>();
		terms.schedule(termId).grades().forEach(grade -> periodsByGrade.put(grade.grade(), grade.periodsByDay()));
		List<List<Integer>> limits = terms.classes(termId)
			.stream()
			.filter(schoolClass -> input.classIds().contains(schoolClass.id()))
			.map(schoolClass -> periodsByGrade.get(schoolClass.grade()))
			.filter(days -> days != null)
			.toList();
		Set<Integer> blocks = new HashSet<>();
		Set<Slot> occupied = new HashSet<>();
		for (FixedSlot fixed : input.fixedSlots()) {
			if (fixed.block() >= input.blocks().size() || !blocks.add(fixed.block())) {
				throw ApiException.invalid("고정할 수업을 다시 선택해 주세요.");
			}
			int last = fixed.period() + input.blocks().get(fixed.block()) - 1;
			int limit = limits.stream().mapToInt(days -> days.get(fixed.day() - 1)).min().orElse(MAX_PERIODS);
			if (last > limit) {
				throw ApiException.invalid("고정한 시간이 그날의 마지막 교시를 넘습니다.");
			}
			for (int period = fixed.period(); period <= last; period++) {
				if (!occupied.add(new Slot(fixed.day(), period))) {
					throw ApiException.invalid("고정한 시간이 서로 겹칩니다.");
				}
			}
		}
	}

	private static boolean hasDuplicates(List<UUID> ids) {
		return new HashSet<>(ids).size() != ids.size();
	}

	private void copy(UUID sourceId, UUID targetId) {
		terms.replaceSchedule(targetId, terms.schedule(sourceId));
		Map<UUID, UUID> classIds = new HashMap<>();
		for (SchoolClass source : terms.classes(sourceId)) {
			SchoolClass copied = terms.insertClass(targetId,
					new SchoolClass.Input(source.grade(), source.number(), source.homeRoomId()));
			classIds.put(source.id(), copied.id());
		}
		terms.teacherConditions(sourceId).forEach(condition -> terms.replaceTeacherCondition(targetId, condition));
		for (Lesson lesson : lessons.list(sourceId)) {
			List<SectionInput> sections = new ArrayList<>();
			lesson.sections()
				.forEach(section -> sections
					.add(new SectionInput(section.subjectId(), section.roomId(), section.teacherIds())));
			lessons.insert(targetId, new Lesson.Input(lesson.name(),
					lesson.classIds().stream().map(classIds::get).toList(), lesson.blocks(), sections,
					lesson.fixedSlots()));
		}
	}

}
