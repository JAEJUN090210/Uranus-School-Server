package com.uranus.school.masterdata;

import java.util.function.Supplier;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.database.DatabaseScope;

/** 로그인한 사용자의 학교 범위에서 실행한다. */
@Component
class SchoolScope {

	private final DatabaseScope scope;

	SchoolScope(DatabaseScope scope) {
		this.scope = scope;
	}

	<T> T call(Supplier<T> work) {
		Jwt jwt = (Jwt) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		return scope.school(CurrentAccount.from(jwt).schoolId(), work);
	}

	void run(Runnable work) {
		call(() -> {
			work.run();
			return null;
		});
	}

}
