package com.uranus.school.timetable.solver;

import ai.timefold.solver.core.impl.heuristic.selector.common.decorator.SelectionFilter;
import ai.timefold.solver.core.impl.heuristic.selector.move.generic.SelectorBasedSwapMove;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;

/** 학급, 교사, 교실을 함께 쓰는 수업끼리만 맞바꾼다. 관계없는 수업의 맞바꾸기는 거의 도움이 되지 않는다. */
public class RelatedSwapFilter implements SelectionFilter<BlockPlan, SelectorBasedSwapMove<BlockPlan>> {

	@Override
	public boolean accept(ScoreDirector<BlockPlan> scoreDirector, SelectorBasedSwapMove<BlockPlan> move) {
		return ((Block) move.getLeftEntity()).sharesResource((Block) move.getRightEntity());
	}

}
