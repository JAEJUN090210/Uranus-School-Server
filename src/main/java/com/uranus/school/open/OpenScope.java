package com.uranus.school.open;

import java.util.function.Function;

import com.uranus.school.common.ApiException;
import com.uranus.school.database.DatabaseScope;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** API 키를 발급받은 학교의 범위에서 실행한다. 조회마다 필요한 승인을 반드시 고르게 한다. */
@Component
public class OpenScope {

	private final DatabaseScope scope;

	OpenScope(DatabaseScope scope) {
		this.scope = scope;
	}

	/** 학생 앱과 같은 조회. 모든 키가 할 수 있으므로 교사 이름과 사유를 학생에게처럼 가려야 한다. */
	public <T> T likeStudents(Function<OpenCaller, T> work) {
		OpenCaller caller = caller();
		return scope.school(caller.schoolId(), () -> work.apply(caller));
	}

	/** 학교 관리자가 승인한 키만 할 수 있는 조회. */
	public <T> T approved(ApiPermission permission, Function<OpenCaller, T> work) {
		OpenCaller caller = caller();
		if (!caller.has(permission)) {
			throw ApiException.permissionRequired(permission.name());
		}
		return scope.school(caller.schoolId(), () -> work.apply(caller));
	}

	private static OpenCaller caller() {
		return (OpenCaller) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
	}

}
