package com.uranus.school.change;

import java.util.UUID;

import org.springframework.stereotype.Component;

/** 공개한 시간표가 바뀌면 이전 시간표에 붙어 있던 날짜별 변경을 정리한다. 수업 삭제는 날짜에 붙으므로 그대로 둔다. */
@Component
public class TimetableReplacement {

	private final SubstitutionRepository substitutions;

	private final SwapRepository swaps;

	private final MakeupRepository makeups;

	private final DayPlanRepository plans;

	private final LostChanges lost;

	TimetableReplacement(SubstitutionRepository substitutions, SwapRepository swaps, MakeupRepository makeups,
			DayPlanRepository plans, LostChanges lost) {
		this.substitutions = substitutions;
		this.swaps = swaps;
		this.makeups = makeups;
		this.plans = plans;
		this.lost = lost;
	}

	/** 공개하거나 취소한 직후 같은 트랜잭션에서 호출한다. 사용자가 동의하지 않았으면 공개도 되돌려진다. */
	public void cancelOrphans(UUID termId, boolean confirmed) {
		lost.cancel(substitutions.orphans(termId), swaps.orphans(termId),
				makeups.upcoming(termId).stream().filter(this::clashes).toList(), confirmed, "다른 시간표가 공개되어 취소되었습니다.");
	}

	/** 새 시간표의 수업과 겹치는 보강. 겹치지 않으면 그대로 둔다. */
	private boolean clashes(Makeup makeup) {
		DayPlan plan = plans.plan(makeup.date(), makeup.date());
		return plan.makeup(makeup.id()).flatMap(plan::clash).isPresent();
	}

}
