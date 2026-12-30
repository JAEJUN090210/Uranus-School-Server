package com.uranus.school.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.masterdata.Slot;
import com.uranus.school.timetable.Issue.Type;

import org.junit.jupiter.api.Test;

class TimetableCheckerTests {

	private final UUID classA = UUID.randomUUID();

	private final UUID classB = UUID.randomUUID();

	private final UUID kim = UUID.randomUUID();

	private final UUID lee = UUID.randomUUID();

	private final UUID lab = UUID.randomUUID();

	private final Conditions conditions = new Conditions(
			Map.of(classA, List.of(7, 7, 6, 7, 7), classB, List.of(7, 7, 6, 7, 7)),
			Map.of(lee, Set.of(new Slot(5, 7))), 5, 3, Map.of(lee, 2), Map.of());

	@Test
	void acceptsValidTimetable() {
		assertThat(violations(unit(1, classA, kim, 1, 1), unit(1, classB, lee, 1, 1), unit(2, classB, kim, 1, 2)))
			.isEmpty();
	}

	@Test
	void findsOverlapsIncludingTheSecondHourOfDoubleLessons() {
		assertThat(violations(unit(2, classA, kim, 1, 1), unit(1, classA, lee, 1, 2)))
			.containsExactly(Type.CLASS_OVERLAP);
		assertThat(violations(unit(2, classA, kim, 1, 1), unit(1, classB, kim, 1, 2)))
			.containsExactly(Type.TEACHER_OVERLAP);
		assertThat(violations(inLab(classA, kim), inLab(classB, lee))).containsExactly(Type.ROOM_OVERLAP);
	}

	@Test
	void findsLessonsOutsideAllowedTimes() {
		assertThat(violations(unit(2, classA, kim, 3, 6))).containsExactly(Type.OUTSIDE_SCHEDULE);
		assertThat(violations(unit(1, classA, lee, 5, 7))).containsExactly(Type.TEACHER_UNAVAILABLE);
		assertThat(violations(unit(1, classA, kim, 1, 1).at(null))).containsExactly(Type.UNPLACED);
		Unit fixed = new Unit(UUID.randomUUID(), UUID.randomUUID(), 1, Set.of(classA), Set.of(kim), Set.of(), Set.of(),
				new Slot(1, 2), new Slot(1, 1), true);
		assertThat(violations(fixed)).containsExactly(Type.FIXED_MOVED);
	}

	@Test
	void appliesTeacherLimitsAndExceptions() {
		assertThat(violations(unit(2, classA, kim, 1, 1), unit(2, classB, kim, 1, 3)))
			.containsExactly(Type.TEACHER_CONSECUTIVE_LIMIT);
		assertThat(violations(unit(2, classA, kim, 1, 1), unit(1, classB, kim, 1, 3), unit(3, classB, kim, 1, 5)))
			.containsExactly(Type.TEACHER_DAILY_LIMIT);
		assertThat(violations(unit(2, classA, lee, 1, 1), unit(1, classB, lee, 1, 5)))
			.containsExactly(Type.TEACHER_DAILY_LIMIT);
	}

	@Test
	void warnsAboutRepeatedSubjects() {
		Unit first = unit(1, classA, kim, 1, 1);

		assertThat(TimetableChecker.warnings(List.of(first, sameSubject(first, 1, 5)))).extracting(Issue::type)
			.containsExactly(Type.SUBJECT_REPEATED_IN_DAY);
		assertThat(TimetableChecker.warnings(List.of(first, sameSubject(first, 2, 1)))).extracting(Issue::type)
			.containsExactly(Type.SUBJECT_ALWAYS_SAME_PERIOD);
	}

	@Test
	void optionsExplainWhyASlotIsBlocked() {
		Unit moving = unit(1, classA, lee, 1, 1);
		Unit other = unit(1, classA, kim, 1, 2);

		var options = TimetableChecker.options(List.of(moving, other), moving, conditions);

		assertThat(options).hasSize(34);
		assertThat(option(options, 1, 1).problems()).isEmpty();
		assertThat(option(options, 5, 7).problems()).containsExactly(Type.TEACHER_UNAVAILABLE);
		assertThat(option(options, 1, 2).moves()).as("같은 학급의 수업이 있으면 맞바꾼다")
			.containsExactly(new TimetableChecker.Move(moving.id(), new Slot(1, 2)),
					new TimetableChecker.Move(other.id(), new Slot(1, 1)));
		assertThat(option(options, 1, 2).problems()).isEmpty();
	}

	@Test
	void optionsCheckBothSidesOfASwap() {
		Unit moving = unit(1, classA, kim, 1, 1);
		Unit partner = unit(1, classA, lee, 2, 1);
		Unit partnerBusy = unit(1, classB, lee, 1, 1);

		var option = option(TimetableChecker.options(List.of(moving, partner, partnerBusy), moving, conditions), 2, 1);

		assertThat(option.moves()).hasSize(2);
		assertThat(option.problems()).containsExactly(Type.TEACHER_OVERLAP);
		assertThat(option.conflictingBlockIds()).containsExactly(partnerBusy.id());
	}

	@Test
	void optionsSwapTwoSingleLessonsWithADoubleLesson() {
		Unit moving = unit(2, classA, kim, 1, 1);
		Unit first = unit(1, classA, lee, 2, 3);
		Unit second = unit(1, classA, UUID.randomUUID(), 2, 4);
		var options = TimetableChecker.options(List.of(moving, first, second), moving, conditions);

		assertThat(option(options, 2, 3).moves()).extracting(TimetableChecker.Move::slot)
			.containsExactly(new Slot(2, 3), new Slot(1, 1), new Slot(1, 2));
		assertThat(option(options, 2, 3).problems()).isEmpty();
	}

	@Test
	void optionsDoNotSwapWithLessonsThatCannotMove() {
		Unit moving = unit(1, classA, kim, 1, 1);
		Unit doubled = unit(2, classA, lee, 2, 1);
		Unit pinned = new Unit(UUID.randomUUID(), UUID.randomUUID(), 1, Set.of(classA), Set.of(lee), Set.of(), Set.of(),
				new Slot(3, 1), null, true);
		var options = TimetableChecker.options(List.of(moving, doubled, pinned), moving, conditions);

		for (var option : List.of(option(options, 2, 1), option(options, 3, 1))) {
			assertThat(option.moves()).hasSize(1);
			assertThat(option.problems()).containsExactly(Type.CLASS_OVERLAP);
			assertThat(option.conflictingBlockIds()).hasSize(1);
		}
	}

	@Test
	void optionsWarnAboutRepeatedSubjects() {
		Unit moving = unit(1, classA, kim, 1, 1);
		var options = TimetableChecker.options(List.of(moving, sameSubject(moving, 2, 3)), moving, conditions);

		assertThat(option(options, 2, 1).warnings()).containsExactly(Type.SUBJECT_REPEATED_IN_DAY);
		assertThat(option(options, 3, 1).warnings()).isEmpty();
	}

	private static TimetableChecker.Option option(List<TimetableChecker.Option> options, int day, int period) {
		return options.stream().filter(option -> option.slot().equals(new Slot(day, period))).findFirst().orElseThrow();
	}

	private List<Type> violations(Unit... units) {
		return TimetableChecker.violations(List.of(units), conditions).stream().map(Issue::type).toList();
	}

	private Unit inLab(UUID classId, UUID teacherId) {
		return new Unit(UUID.randomUUID(), UUID.randomUUID(), 1, Set.of(classId), Set.of(teacherId), Set.of(lab),
				Set.of(), new Slot(1, 1), null, false);
	}

	private static Unit sameSubject(Unit unit, int day, int period) {
		return new Unit(UUID.randomUUID(), unit.lessonId(), 1, unit.classIds(), unit.teacherIds(), Set.of(),
				unit.subjectKeys(), new Slot(day, period), null, false);
	}

	private static Unit unit(int length, UUID classId, UUID teacherId, int day, int period) {
		return new Unit(UUID.randomUUID(), UUID.randomUUID(), length, Set.of(classId), Set.of(teacherId), Set.of(),
				Set.of(UUID.randomUUID().toString()), new Slot(day, period), null, false);
	}

}
