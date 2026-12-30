package com.uranus.school.account;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.uranus.school.auth.SessionRepository;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.masterdata.Teacher;
import com.uranus.school.masterdata.TeacherRepository;
import com.uranus.school.school.SchoolRepository;

/** 학교 소속 계정(관리자, 교사)을 관리한다. */
@Service
public class AccountService {

	private final DatabaseScope scope;

	private final SchoolRepository schools;

	private final AccountRepository accounts;

	private final SessionRepository sessions;

	private final TeacherRepository teachers;

	private final Passwords passwords;

	AccountService(DatabaseScope scope, SchoolRepository schools, AccountRepository accounts,
			SessionRepository sessions, TeacherRepository teachers, Passwords passwords) {
		this.scope = scope;
		this.schools = schools;
		this.accounts = accounts;
		this.sessions = sessions;
		this.teachers = teachers;
		this.passwords = passwords;
	}

	/** 임시 비밀번호는 발급 응답에서 한 번만 보여준다. */
	public record Issued(AccountView account, String temporaryPassword) {
	}

	public List<AccountView> list(UUID schoolId, Role role) {
		return scope.school(schoolId, () -> {
			requireSchool(schoolId);
			return accounts.list(schoolId, role);
		});
	}

	public List<AccountView> list(UUID schoolId) {
		return scope.school(schoolId, () -> accounts.list(schoolId));
	}

	/** 등록된 교사에게 로그인 계정을 발급하고 연결한다. */
	public Issued createForTeacher(UUID schoolId, UUID teacherId, String loginId) {
		String password = passwords.temporary();
		String hash = passwords.hashNew(password);
		return scope.school(schoolId, () -> {
			Teacher teacher = teachers.findForUpdate(teacherId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (teacher.accountId() != null) {
				throw new ApiException(ErrorCode.ACCOUNT_ALREADY_LINKED);
			}
			AccountView account = accounts
				.insert(schoolId, Role.TEACHER, loginId.toLowerCase(Locale.ROOT), teacher.name(), hash)
				.orElseThrow(() -> new ApiException(ErrorCode.LOGIN_ID_TAKEN));
			teachers.linkAccount(teacherId, account.id());
			return new Issued(account, password);
		});
	}

	public Issued create(UUID schoolId, Role role, String loginId, String name) {
		String password = passwords.temporary();
		String hash = passwords.hashNew(password);
		return scope.school(schoolId, () -> {
			requireSchool(schoolId);
			AccountView account = accounts
				.insert(schoolId, role, loginId.toLowerCase(Locale.ROOT), name.strip(), hash)
				.orElseThrow(() -> new ApiException(ErrorCode.LOGIN_ID_TAKEN));
			return new Issued(account, password);
		});
	}

	/** 임시 비밀번호로 바꾸고 모든 기기에서 로그아웃한다. 로그인 제한도 함께 풀린다. */
	public Issued resetPassword(UUID schoolId, Role role, UUID accountId) {
		String password = passwords.temporary();
		String hash = passwords.hashNew(password);
		return scope.school(schoolId, () -> {
			Account account = requireAccount(schoolId, role, accountId);
			accounts.updatePassword(accountId, hash, true);
			sessions.deleteByAccount(accountId);
			return new Issued(
					new AccountView(accountId, role, account.loginId(), account.name(), account.active(), true, false), password);
		});
	}

	/** 비활성화하면 모든 기기에서 로그아웃한다. */
	public AccountView setActive(UUID schoolId, Role role, UUID accountId, boolean active) {
		return scope.school(schoolId, () -> {
			Account account = requireAccount(schoolId, role, accountId);
			accounts.updateActive(accountId, active);
			if (!active) {
				sessions.deleteByAccount(accountId);
			}
			return new AccountView(accountId, role, account.loginId(), account.name(), active,
					account.mustChangePassword(), account.locked());
		});
	}

	private void requireSchool(UUID schoolId) {
		if (schools.findById(schoolId).isEmpty()) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
	}

	private Account requireAccount(UUID schoolId, Role role, UUID accountId) {
		return accounts.findByIdForUpdate(accountId)
			.filter(account -> schoolId.equals(account.schoolId()) && account.role() == role)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

}
