package com.uranus.school.timetable.solver;

import java.time.Duration;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.Solver;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.constructionheuristic.ConstructionHeuristicPhaseConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.UnionMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.factory.MoveIteratorFactoryConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.ChangeMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.SwapMoveSelectorConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationCompositionStyle;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;

import com.uranus.school.masterdata.Slot;
import com.uranus.school.timetable.Conditions;
import com.uranus.school.timetable.Unit;
import com.uranus.school.timetable.Weights;

/** 자동 편성 한 번. solve를 부른 스레드에서 계산하며, 다른 스레드에서 stop으로 끝낼 수 있다. */
public class PlanSolver {

	/**
	 * @param hardPenalty 반드시 지킬 조건을 어긴 정도. 0이면 모두 지켰다.
	 * @param softPenalty 가능한 한 지킬 조건을 어긴 정도. 작을수록 좋다.
	 */
	public record Progress(long hardPenalty, long softPenalty) {
	}

	private final BlockPlan problem;

	private final Solver<BlockPlan> solver;

	public PlanSolver(List<Unit> units, Conditions conditions, Weights weights, Duration limit, Duration unimproved,
			Consumer<Progress> onProgress) {
		this.problem = toProblem(units, conditions, weights);
		this.solver = SolverFactory.<BlockPlan>create(config(limit, unimproved)).buildSolver();
		this.solver.addEventListener(event -> {
			if (event.isNewBestSolutionInitialized()) {
				HardSoftScore score = event.getNewBestSolution().getScore();
				onProgress.accept(new Progress(-score.hardScore(), -score.softScore()));
			}
		});
	}

	/** 수업 조각별 시작 위치. */
	public Map<UUID, Slot> solve() {
		Map<UUID, Slot> starts = new HashMap<>();
		if (problem.getBlocks().isEmpty()) {
			return starts;
		}
		solver.solve(problem).getBlocks().forEach(block -> starts.put(block.getId(), block.getStart()));
		return starts;
	}

	public void stop() {
		solver.terminateEarly();
	}

	/** 반드시 지킬 조건을 모두 만족한 뒤 한동안 나아지지 않으면 제한 시간 전에 끝낸다. */
	private static SolverConfig config(Duration limit, Duration unimproved) {
		TerminationConfig converged = new TerminationConfig()
			.withTerminationCompositionStyle(TerminationCompositionStyle.AND)
			.withBestScoreFeasible(true)
			.withUnimprovedSpentLimit(unimproved);
		return new SolverConfig().withSolutionClass(BlockPlan.class)
			.withEntityClasses(Block.class)
			.withConstraintProviderClass(PlanConstraints.class)
			.withPhases(new ConstructionHeuristicPhaseConfig(),
					new LocalSearchPhaseConfig().withMoveSelectorConfig(moves()))
			.withTerminationConfig(new TerminationConfig().withTerminationCompositionStyle(TerminationCompositionStyle.OR)
				.withTerminationConfigList(List.of(new TerminationConfig().withSpentLimit(limit), converged)));
	}

	/** 비율은 30학급 규모의 자료로 시험해 정했다. 연쇄 이동이 없으면 충돌이 한두 건 남는다. */
	private static UnionMoveSelectorConfig moves() {
		return new UnionMoveSelectorConfig(List.of(new ChangeMoveSelectorConfig().withFixedProbabilityWeight(1.0),
				new SwapMoveSelectorConfig().withFilterClass(RelatedSwapFilter.class).withFixedProbabilityWeight(3.0),
				new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(ChainMove.Factory.class)
					.withFixedProbabilityWeight(8.0)));
	}

	private static BlockPlan toProblem(List<Unit> units, Conditions conditions, Weights weights) {
		Map<UUID, Integer> resourceIndex = new HashMap<>();
		Map<UUID, TeacherLimit> teachers = new HashMap<>();
		for (Unit unit : units) {
			for (var ids : List.of(unit.classIds(), unit.teacherIds(), unit.roomIds())) {
				ids.forEach(id -> resourceIndex.putIfAbsent(id, resourceIndex.size()));
			}
			unit.teacherIds()
				.forEach(id -> teachers.computeIfAbsent(id,
						key -> new TeacherLimit(conditions.maxDaily(key), conditions.maxConsecutive(key))));
		}
		List<Block> blocks = new ArrayList<>();
		for (Unit unit : units) {
			BitSet resources = new BitSet();
			for (var ids : List.of(unit.classIds(), unit.teacherIds(), unit.roomIds())) {
				ids.forEach(id -> resources.set(resourceIndex.get(id)));
			}
			blocks.add(new Block(unit.id(), unit.length(), resources, resourceIndex.size(),
					unit.teacherIds().stream().map(teachers::get).toList(), List.copyOf(unit.subjectKeys()),
					conditions.possibleStarts(unit), unit.pinned() ? unit.at() : null, unit.pinned()));
		}
		return new BlockPlan(blocks,
				ConstraintWeightOverrides.of(Map.of(PlanConstraints.SUBJECT_SPREAD,
						HardSoftScore.ofSoft(weights.subjectSpread().weight), PlanConstraints.TEACHER_BALANCE,
						HardSoftScore.ofSoft(weights.teacherBalance().weight), PlanConstraints.PERIOD_VARIETY,
						HardSoftScore.ofSoft(weights.periodVariety().weight))));
	}

}
