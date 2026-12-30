package com.uranus.school.account;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.uranus.school.database.DatabaseScope;

/** 운영자가 한 명도 없으면 환경 변수로 첫 운영자를 만든다. */
@Component
class OperatorBootstrap implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(OperatorBootstrap.class);

	private final DatabaseScope scope;

	private final AccountRepository accounts;

	private final Passwords passwords;

	private final String loginId;

	private final String password;

	OperatorBootstrap(DatabaseScope scope, AccountRepository accounts, Passwords passwords,
			@Value("${uranus.bootstrap-operator.login-id}") String loginId,
			@Value("${uranus.bootstrap-operator.password}") String password) {
		this.scope = scope;
		this.accounts = accounts;
		this.passwords = passwords;
		this.loginId = loginId;
		this.password = password;
	}

	@Override
	public void run(ApplicationArguments args) {
		if (scope.platform(accounts::operatorExists)) {
			return;
		}
		if (loginId.isBlank() || password.isBlank()) {
			log.warn("운영자 계정이 없습니다. URANUS_OPERATOR_LOGIN_ID와 URANUS_OPERATOR_PASSWORD를 설정하고 다시 시작하세요.");
			return;
		}
		if (!loginId.matches(AccountRequests.LOGIN_ID_PATTERN)) {
			throw new IllegalStateException("URANUS_OPERATOR_LOGIN_ID 형식이 올바르지 않습니다.");
		}
		String hash = passwords.hashNew(password);
		scope.platform(() -> accounts.insert(null, Role.OPERATOR, loginId.toLowerCase(Locale.ROOT), "운영자", hash));
		log.info("첫 운영자 계정을 만들었습니다.");
	}

}
