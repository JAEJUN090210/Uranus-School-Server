package com.uranus.school.timetable;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.uranus.school.masterdata.Slot;
import com.uranus.school.timetable.solver.PlanSolver;

import org.junit.jupiter.api.Test;

class PlanSolverTests {

	/** 빈 교시가 없는 15학급. 엔진과 별도로 만든 검사기로 결과를 다시 확인한다. */
	@Test
	void solvesFullSchoolWithoutViolations() {
		SampleSchool school = new SampleSchool(5, 1);

		Map<UUID, Slot> starts = new PlanSolver(school.units, school.conditions, Weights.DEFAULT,
				Duration.ofSeconds(40), Duration.ofSeconds(1), progress -> {
				}).solve();

		List<Unit> placed = school.units.stream().map(unit -> unit.at(starts.get(unit.id()))).toList();
		assertThat(TimetableChecker.violations(placed, school.conditions)).isEmpty();
	}

}
