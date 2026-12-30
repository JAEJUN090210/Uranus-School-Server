package com.uranus.school.timetable.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintCollectors;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;

/** 교시 수와 교사 불가 시간은 Block의 시작 위치 후보에서 미리 제외하므로 여기에 없다. */
public class PlanConstraints implements ConstraintProvider {

	static final String SUBJECT_SPREAD = "subjectSpread";

	static final String TEACHER_BALANCE = "teacherBalance";

	static final String PERIOD_VARIETY = "periodVariety";

	@Override
	public Constraint[] defineConstraints(ConstraintFactory factory) {
		return new Constraint[] { overlap(factory), teacherLimit(factory), subjectSpread(factory),
				teacherBalance(factory), periodVariety(factory) };
	}

	private Constraint overlap(ConstraintFactory factory) {
		return factory
			.forEachUniquePair(Block.class, Joiners.equal(Block::getDay),
					Joiners.overlapping(Block::getPeriod, Block::getEnd), Joiners.filtering(Block::sharesResource))
			.penalize(HardSoftScore.ONE_HARD, Block::conflictWith)
			.asConstraint("overlap");
	}

	private Constraint teacherLimit(ConstraintFactory factory) {
		return factory.forEach(Block.class)
			.flatten(Block::teachers)
			.groupBy((block, teacher) -> teacher, (block, teacher) -> block.getDay(),
					ConstraintCollectors.toList((block, teacher) -> block))
			.filter((teacher, day, blocks) -> teacher.excess(blocks) > 0)
			.penalize(HardSoftScore.ONE_HARD, (teacher, day, blocks) -> teacher.excess(blocks))
			.asConstraint("teacherLimit");
	}

	private Constraint subjectSpread(ConstraintFactory factory) {
		return factory.forEach(Block.class)
			.flatten(Block::subjectKeys)
			.groupBy((block, subject) -> subject, (block, subject) -> block.getDay(), ConstraintCollectors.countBi())
			.filter((subject, day, count) -> count > 1)
			.penalize(HardSoftScore.ONE_SOFT, (subject, day, count) -> count - 1)
			.asConstraint(SUBJECT_SPREAD);
	}

	/** 제곱의 합은 수업을 고르게 나눌수록 작아진다. */
	private Constraint teacherBalance(ConstraintFactory factory) {
		return factory.forEach(Block.class)
			.flatten(Block::teachers)
			.groupBy((block, teacher) -> teacher, (block, teacher) -> block.getDay(),
					ConstraintCollectors.sum((block, teacher) -> block.length()))
			.penalize(HardSoftScore.ONE_SOFT, (teacher, day, load) -> load * load)
			.asConstraint(TEACHER_BALANCE);
	}

	private Constraint periodVariety(ConstraintFactory factory) {
		return factory.forEach(Block.class)
			.flatten(Block::subjectKeys)
			.groupBy((block, subject) -> subject, (block, subject) -> block.getPeriod(),
					ConstraintCollectors.countBi())
			.filter((subject, period, count) -> count > 1)
			.penalize(HardSoftScore.ONE_SOFT, (subject, period, count) -> count - 1)
			.asConstraint(PERIOD_VARIETY);
	}

}
