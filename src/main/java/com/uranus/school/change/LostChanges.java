package com.uranus.school.change;

import java.util.Collection;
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

/** 다른 일 때문에 더는 둘 수 없는 대강과 교체를 취소한다. */
@Component
class LostChanges {

	private final SubstitutionRepository substitutions;

	private final SwapRepository swaps;

	LostChanges(SubstitutionRepository substitutions, SwapRepository swaps) {
		this.substitutions = substitutions;
		this.swaps = swaps;
	}

	/** 취소될 변경. 둘 중 하나만 있다. */
	record Lost(Substitution substitution, Swap swap) {
	}

	/**
	 * 원인이 된 일과 같은 트랜잭션에서 호출한다. 취소할 변경이 있는데 사용자가 아직 동의하지 않았으면 목록과 함께 거절하므로 그 일도
	 * 되돌려진다.
	 *
	 * @param note 교체에 남길 이유
	 */
	void cancel(Collection<Substitution> lostSubstitutions, List<Swap> lostSwaps, boolean confirmed, String note) {
		Map<UUID, Substitution> lost = new LinkedHashMap<>();
		lostSubstitutions.forEach(item -> lost.put(item.id(), item));
		// 교체한 수업에 배정한 대강은 교체와 함께 취소한다. 원래 자리에서는 겹칠 수 있다.
		lostSwaps.stream()
			.filter(swap -> swap.status() == Status.APPLIED)
			.flatMap(swap -> Stream.of(swap.requester(), swap.peer()))
			.flatMap((Side side) -> substitutions.listOfLesson(side.blockId(), side.date()).stream())
			.forEach(item -> lost.put(item.id(), item));
		if (lostSwaps.isEmpty() && lost.isEmpty()) {
			return;
		}
		if (!confirmed) {
			throw ApiException.withIssues(ErrorCode.CHANGES_WILL_BE_CANCELLED,
					Stream.concat(lost.values().stream().map(item -> new Lost(item, null)),
							lostSwaps.stream().map(item -> new Lost(null, item)))
						.toList());
		}
		lost.keySet().forEach(substitutions::delete);
		lostSwaps.forEach(item -> swaps.update(item.id(), Status.CANCELLED, note));
	}

}
