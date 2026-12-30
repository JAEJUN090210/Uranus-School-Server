package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

import org.springframework.stereotype.Component;

/** 공개한 시간표가 바뀌면 이전 시간표에 붙어 있던 날짜별 변경을 정리한다. */
@Component
public class TimetableReplacement {

	private final ChangeRepository changes;

	TimetableReplacement(ChangeRepository changes) {
		this.changes = changes;
	}

	/**
	 * 공개하거나 취소한 직후 같은 트랜잭션에서 호출한다. 없어질 변경이 있는데 사용자가 아직 동의하지 않았으면
	 * 목록과 함께 거절하므로 공개도 되돌려진다.
	 */
	public void cancelOrphans(UUID termId, LocalDate from, boolean confirmed) {
		List<Substitution> orphans = changes.orphans(termId, from);
		if (!orphans.isEmpty() && !confirmed) {
			throw ApiException.withIssues(ErrorCode.CHANGES_WILL_BE_CANCELLED, orphans);
		}
		orphans.forEach(item -> changes.delete(item.id()));
	}

}
