package com.uranus.school.school;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;

@Service
class SchoolService {

	private static final int CODE_ATTEMPTS = 5;

	private final DatabaseScope scope;

	private final SchoolRepository schools;

	SchoolService(DatabaseScope scope, SchoolRepository schools) {
		this.scope = scope;
		this.schools = schools;
	}

	List<School> list() {
		return scope.platform(schools::findAll);
	}

	School create(String name) {
		return withUniqueCode(() -> scope.platform(() -> schools.insert(name.strip(), SchoolCodes.generate())));
	}

	School get(UUID schoolId) {
		return scope.school(schoolId, () -> schools.findById(schoolId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	SchoolSettings settings(UUID schoolId) {
		return scope.school(schoolId, () -> schools.settings(schoolId));
	}

	SchoolSettings updateSettings(UUID schoolId, SchoolSettings settings) {
		return scope.school(schoolId, () -> {
			schools.updateSettings(schoolId, settings);
			return settings;
		});
	}

	/** 기존 코드는 바로 쓸 수 없게 된다. 이미 로그인한 교사는 로그아웃되지 않는다. */
	School reissueCode(UUID schoolId) {
		return withUniqueCode(
				() -> scope.school(schoolId, () -> schools.updateCode(schoolId, SchoolCodes.generate())))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static <T> T withUniqueCode(Supplier<T> work) {
		for (int attempt = 1;; attempt++) {
			try {
				return work.get();
			}
			catch (DuplicateKeyException ex) {
				if (attempt == CODE_ATTEMPTS) {
					throw ex;
				}
			}
		}
	}

}
