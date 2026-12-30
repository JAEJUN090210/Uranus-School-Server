package com.uranus.school.timetable.solver;

import java.util.List;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.score.HardSoftScore;

@PlanningSolution
public class BlockPlan {

	@PlanningEntityCollectionProperty
	private List<Block> blocks;

	private ConstraintWeightOverrides<HardSoftScore> weights;

	@PlanningScore
	private HardSoftScore score;

	public BlockPlan() {
	}

	BlockPlan(List<Block> blocks, ConstraintWeightOverrides<HardSoftScore> weights) {
		this.blocks = blocks;
		this.weights = weights;
	}

	public List<Block> getBlocks() {
		return blocks;
	}

	public void setBlocks(List<Block> blocks) {
		this.blocks = blocks;
	}

	public ConstraintWeightOverrides<HardSoftScore> getWeights() {
		return weights;
	}

	public void setWeights(ConstraintWeightOverrides<HardSoftScore> weights) {
		this.weights = weights;
	}

	public HardSoftScore getScore() {
		return score;
	}

	public void setScore(HardSoftScore score) {
		this.score = score;
	}

}
