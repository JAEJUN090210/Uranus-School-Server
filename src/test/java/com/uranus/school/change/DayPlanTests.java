package com.uranus.school.change;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.change.DayPlan.Problem;
import com.uranus.school.change.DayPlan.Unavailable;

import org.junit.jupiter.api.Test;

class DayPlanTests {

	private static final LocalDate MONDAY = LocalDate.of(2090, 3, 6);

	private static final UUID TERM = UUID.randomUUID();

	private final UUID lee = UUID.randomUUID();

	private final UUID kim = UUID.randomUUID();

	private final UUID lab = UUID.randomUUID();

	private final Placed mine = lesson(MONDAY, 1, 2, lee, null);

	private final Placed peers = lesson(MONDAY.plusDays(1), 3, 2, kim, lab);

	@Test
	void findsLessonsThatOverlapEvenPartly() {
		assertThat(plan(lesson(MONDAY, 2, 1, UUID.randomUUID(), null)).swapProblem(mine, peers)).isEmpty();
		assertThat(plan(lesson(MONDAY, 2, 1, kim, null)).swapProblem(mine, peers)).contains(Problem.PEER_BUSY);
		assertThat(plan(lesson(MONDAY, 3, 1, kim, null)).swapProblem(mine, peers)).as("바로 다음 교시").isEmpty();
		assertThat(plan(lesson(MONDAY.plusDays(1), 2, 2, lee, null)).swapProblem(mine, peers))
			.contains(Problem.REQUESTER_BUSY);
		assertThat(plan(lesson(MONDAY, 1, 1, UUID.randomUUID(), lab)).swapProblem(mine, peers))
			.contains(Problem.ROOM_BUSY);
	}

	@Test
	void respectsTimesWhenTeachersCannotTeach() {
		DayPlan plan = new DayPlan(List.of(mine, peers), Set.of(new Unavailable(TERM, kim, 1, 2)));
		assertThat(plan.swapProblem(mine, peers)).contains(Problem.PEER_UNAVAILABLE);
		assertThat(plan.swapProblem(peers, mine)).contains(Problem.REQUESTER_UNAVAILABLE);
		assertThat(plan.collision(mine, peers)).as("되돌릴 때는 원래 시간표를 따른다").isEmpty();
	}

	@Test
	void lessonsOnTheSameDayCanTradePlaces() {
		Placed later = lesson(MONDAY, 5, 2, kim, null);
		assertThat(new DayPlan(List.of(mine, later), Set.of()).swapProblem(mine, later)).isEmpty();
	}

	@Test
	void lessonsCutByAClosureKeepTheirPlace() {
		Placed cut = new Placed(mine.blockId(), MONDAY, false, false, true, mine.startsAt(), 1, 2, TERM, mine.classes(), 1, Set.of(),
				mine.teachers(), mine.teachers());
		assertThat(new DayPlan(List.of(cut, peers), Set.of()).swapProblem(cut, peers)).contains(Problem.PARTLY_CLOSED);
	}

	@Test
	void findsLessonsThatShareAClassATeacherOrARoom() {
		assertThat(plan(lesson("2-1", MONDAY, 2, 1, kim, lab)).clash(mine)).as("같은 시간의 다른 반").isEmpty();
		assertThat(plan(lesson("2-1", MONDAY, 2, 1, lee, null)).clash(mine)).as("교사").isPresent();
		assertThat(plan(lesson("2-1", MONDAY.plusDays(1), 4, 1, lee, lab)).clash(peers)).as("교실").isPresent();
		assertThat(plan(lesson("1-1", MONDAY, 2, 1, kim, lab)).clash(mine)).as("학급").isPresent();
	}

	private DayPlan plan(Placed other) {
		return new DayPlan(List.of(mine, peers, other), Set.of());
	}

	private static Placed lesson(LocalDate date, int period, int length, UUID teacher, UUID room) {
		return lesson("1-1", date, period, length, teacher, room);
	}

	private static Placed lesson(String schoolClass, LocalDate date, int period, int length, UUID teacher, UUID room) {
		return new Placed(UUID.randomUUID(), date, false, false, false, date.atTime(8 + period, 0), period, length, TERM,
				List.of(schoolClass), 1, room == null ? Set.of() : Set.of(room), Set.of(teacher), Set.of(teacher));
	}

}
