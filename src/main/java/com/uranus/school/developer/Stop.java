package com.uranus.school.developer;

import java.time.OffsetDateTime;

/** 키를 중지했거나 개발자를 제한한 시각과 이유. 학교 관리자는 이유를 적지 않아도 된다. */
record Stop(OffsetDateTime at, String reason) {

	static Stop of(OffsetDateTime at, String reason) {
		return at == null ? null : new Stop(at, reason);
	}

}
