package com.uranus.school.change;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import com.uranus.school.change.Swap.Side;
import com.uranus.school.change.Swap.Status;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

import org.springframework.stereotype.Component;

/** 공개한 시간표가 바뀌면 이전 시간표에 붙어 있던 날짜별 변경을 정리한다. */
@Component
public class TimetableReplacement {

	private final SubstitutionRepository substitutions;

	private final SwapRepository swaps;

	TimetableReplacement(SubstitutionRepository substitutions, SwapRepository swaps) {
		this.substitutions = substitutions;
		this.swaps = swaps;
	}

	/** 취소될 변경. 둘 중 하나만 있다. */
	public record Lost(Substitution substitution, Swap swap) {
	}

	/**
	 * 공개하거나 취소한 직후 같은 트랜잭션에서 호출한다. 없어질 변경이 있는데 사용자가 아직 동의하지 않았으면
	 * 목록과 함께 거절하므로 공개도 되돌려진다.
	 */
	public void cancelOrphans(UUID termId, boolean confirmed) {
		List<Swap> lostSwaps = swaps.orphans(termId);
		Map<UUID, Substitution> lostSubstitutions = new LinkedHashMap<>();
		substitutions.orphans(termId).forEach(item -> lostSubstitutions.put(item.id(), item));
		// 교체한 수업에 배정한 보강은 교체와 함께 취소한다. 원래 자리에서는 겹칠 수 있다.
		lostSwaps.stream()
			.filter(swap -> swap.status() == Status.APPLIED)
			.flatMap(swap -> Stream.of(swap.requester(), swap.peer()))
			.flatMap((Side side) -> substitutions.listOfLesson(side.blockId(), side.date()).stream())
			.forEach(item -> lostSubstitutions.put(item.id(), item));
		if (lostSwaps.isEmpty() && lostSubstitutions.isEmpty()) {
			return;
		}
		if (!confirmed) {
			throw ApiException.withIssues(ErrorCode.CHANGES_WILL_BE_CANCELLED,
					Stream.concat(lostSubstitutions.values().stream().map(item -> new Lost(item, null)),
							lostSwaps.stream().map(item -> new Lost(null, item)))
						.toList());
		}
		lostSubstitutions.keySet().forEach(substitutions::delete);
		lostSwaps.forEach(item -> swaps.update(item.id(), Status.CANCELLED, "다른 시간표가 공개되어 취소되었습니다."));
	}

}
