package com.uranus.school.auth;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.uranus.school.account.Account;
import com.uranus.school.account.AccountRepository;
import com.uranus.school.account.Passwords;
import com.uranus.school.account.Role;
import com.uranus.school.auth.SessionRepository.Session;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.school.School;
import com.uranus.school.school.SchoolCodes;
import com.uranus.school.school.SchoolRepository;

@Service
class AuthService {

	private final DatabaseScope scope;

	private final SchoolRepository schools;

	private final AccountRepository accounts;

	private final SessionRepository sessions;

	private final Passwords passwords;

	private final JwtEncoder jwtEncoder;

	private final AuthProperties properties;

	AuthService(DatabaseScope scope, SchoolRepository schools, AccountRepository accounts, SessionRepository sessions,
			Passwords passwords, JwtEncoder jwtEncoder, AuthProperties properties) {
		this.scope = scope;
		this.schools = schools;
		this.accounts = accounts;
		this.sessions = sessions;
		this.passwords = passwords;
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
	}

	record Tokens(String accessToken, long expiresIn, String refreshToken, boolean mustChangePassword) {
	}

	record Me(UUID id, String loginId, String name, Role role, boolean mustChangePassword, School school) {
	}

	/** 실패 횟수와 세션 삭제가 저장되도록 오류를 트랜잭션 밖에서 던지기 위한 결과. */
	private record Result(Tokens tokens, ErrorCode error) {

		static Result failed(ErrorCode error) {
			return new Result(null, error);
		}

		Tokens orThrow() {
			if (error != null) {
				throw new ApiException(error);
			}
			return tokens;
		}

	}

	/** 학교 코드가 없으면 운영자 로그인으로 처리한다. */
	Tokens login(String schoolCode, String loginId, String password) {
		UUID schoolId = null;
		if (schoolCode != null && !schoolCode.isBlank()) {
			Optional<School> school = scope.platform(() -> schools.findByCode(SchoolCodes.normalize(schoolCode)));
			if (school.isEmpty()) {
				passwords.simulateCheck(password);
				throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
			}
			schoolId = school.get().id();
		}
		UUID owner = schoolId;
		return scope.owner(owner, () -> {
			Optional<Account> found = accounts.findByLoginIdForUpdate(owner, loginId.strip().toLowerCase(Locale.ROOT));
			if (found.isEmpty()) {
				passwords.simulateCheck(password);
				return Result.failed(ErrorCode.INVALID_CREDENTIALS);
			}
			Account account = found.get();
			ErrorCode error = checkPassword(account, password, ErrorCode.INVALID_CREDENTIALS);
			if (error != null) {
				return Result.failed(error);
			}
			return new Result(startSession(account, account.mustChangePassword()), null);
		}).orThrow();
	}

	/** 갱신 토큰은 한 번만 쓸 수 있다. 이미 쓴 토큰이 다시 오면 유출로 보고 세션을 끊는다. */
	Tokens refresh(String refreshToken) {
		RefreshToken token = RefreshToken.parse(refreshToken)
			.orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED));
		Session session = scope.platform(() -> sessions.findValid(token.sessionId()))
			.orElseThrow(() -> new ApiException(ErrorCode.SESSION_EXPIRED));
		return scope.owner(session.schoolId(), () -> {
			Optional<Session> current = sessions.findValidForUpdate(token.sessionId());
			if (current.isEmpty()) {
				return Result.failed(ErrorCode.SESSION_EXPIRED);
			}
			Optional<Account> account = accounts.findById(session.accountId()).filter(Account::active);
			if (account.isEmpty() || !current.get().tokenHash().equals(RefreshToken.hash(token.secret()))) {
				sessions.delete(token.sessionId());
				return Result.failed(ErrorCode.SESSION_EXPIRED);
			}
			String secret = RefreshToken.newSecret();
			sessions.rotate(token.sessionId(), RefreshToken.hash(secret), properties.refreshTokenTtl());
			return new Result(tokens(account.get(), account.get().mustChangePassword(),
					new RefreshToken(token.sessionId(), secret)), null);
		}).orThrow();
	}

	/** 이미 끝난 세션이어도 성공으로 처리한다. */
	void logout(String refreshToken) {
		RefreshToken.parse(refreshToken).ifPresent(token -> scope.platform(() -> {
			sessions.findValidForUpdate(token.sessionId())
				.filter(session -> session.tokenHash().equals(RefreshToken.hash(token.secret())))
				.ifPresent(session -> sessions.delete(session.id()));
			return null;
		}));
	}

	/** 비밀번호를 바꾸면 모든 기기에서 로그아웃하고, 지금 기기에는 새 토큰을 발급한다. */
	Tokens changePassword(CurrentAccount current, String currentPassword, String newPassword) {
		String hash = passwords.hashNew(newPassword);
		return scope.owner(current.schoolId(), () -> {
			Account account = accounts.findByIdForUpdate(current.id())
				.orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
			ErrorCode error = checkPassword(account, currentPassword, ErrorCode.CURRENT_PASSWORD_MISMATCH);
			if (error != null) {
				return Result.failed(error);
			}
			if (currentPassword.equals(newPassword)) {
				return Result.failed(ErrorCode.PASSWORD_UNCHANGED);
			}
			accounts.updatePassword(account.id(), hash, false);
			sessions.deleteByAccount(account.id());
			return new Result(startSession(account, false), null);
		}).orThrow();
	}

	Me me(CurrentAccount current) {
		return scope.owner(current.schoolId(), () -> {
			Account account = accounts.findById(current.id())
				.filter(Account::active)
				.orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
			School school = current.schoolId() == null ? null : schools.findById(current.schoolId()).orElseThrow();
			return new Me(account.id(), account.loginId(), account.name(), account.role(), account.mustChangePassword(),
					school);
		});
	}

	private ErrorCode checkPassword(Account account, String password, ErrorCode mismatch) {
		if (account.locked()) {
			return ErrorCode.ACCOUNT_LOCKED;
		}
		if (!passwords.matches(password, account.passwordHash())) {
			boolean locked = accounts.recordFailure(account.id(), properties.maxFailedAttempts(),
					properties.lockDuration());
			return locked ? ErrorCode.ACCOUNT_LOCKED : mismatch;
		}
		if (!account.active()) {
			return mismatch;
		}
		accounts.clearFailures(account.id());
		return null;
	}

	private Tokens startSession(Account account, boolean mustChangePassword) {
		String secret = RefreshToken.newSecret();
		UUID sessionId = sessions.create(account.id(), account.schoolId(), RefreshToken.hash(secret),
				properties.refreshTokenTtl());
		return tokens(account, mustChangePassword, new RefreshToken(sessionId, secret));
	}

	private Tokens tokens(Account account, boolean mustChangePassword, RefreshToken refreshToken) {
		Instant now = Instant.now();
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
			.subject(account.id().toString())
			.issuedAt(now)
			.expiresAt(now.plus(properties.accessTokenTtl()))
			.claim(CurrentAccount.ROLE, account.role().name())
			.claim(CurrentAccount.MUST_CHANGE_PASSWORD, mustChangePassword);
		if (account.schoolId() != null) {
			claims.claim(CurrentAccount.SCHOOL_ID, account.schoolId().toString());
		}
		String accessToken = jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
			.getTokenValue();
		return new Tokens(accessToken, properties.accessTokenTtl().toSeconds(), refreshToken.value(),
				mustChangePassword);
	}

}
