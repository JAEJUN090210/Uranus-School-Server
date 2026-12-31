package com.uranus.school.database;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 접근할 데이터의 범위를 정하고 트랜잭션을 실행한다. 범위 밖에서 실행한 SQL에는 어떤 행도 보이지 않는다.
 */
@Component
public class DatabaseScope {

	private final JdbcClient jdbc;

	private final TransactionTemplate transaction;

	DatabaseScope(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
		this.jdbc = jdbc;
		this.transaction = new TransactionTemplate(transactionManager);
	}

	/** 한 학교의 데이터만 다룬다. */
	public <T> T school(UUID schoolId, Supplier<T> work) {
		return run("app.school_id", Objects.requireNonNull(schoolId).toString(), work);
	}

	/** 학교 목록, 운영자 계정, 로그인 세션처럼 학교에 속하지 않는 데이터를 다룬다. */
	public <T> T platform(Supplier<T> work) {
		return run("app.platform", "on", work);
	}

	/** 한 개발자의 API 키와 신청만 다룬다. */
	public <T> T developer(UUID developerId, Supplier<T> work) {
		return run("app.developer_id", Objects.requireNonNull(developerId).toString(), work);
	}

	/** 계정이 속한 범위. 운영자는 학교가 없다. */
	public <T> T owner(UUID schoolIdOrNull, Supplier<T> work) {
		return schoolIdOrNull == null ? platform(work) : school(schoolIdOrNull, work);
	}

	private <T> T run(String setting, String value, Supplier<T> work) {
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("데이터 범위는 중첩할 수 없습니다.");
		}
		return transaction.execute(status -> {
			jdbc.sql("select set_config(:setting, :value, true)")
				.param("setting", setting)
				.param("value", value)
				.query(String.class)
				.single();
			return work.get();
		});
	}

}
