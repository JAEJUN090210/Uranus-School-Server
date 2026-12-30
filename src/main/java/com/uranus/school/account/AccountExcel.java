package com.uranus.school.account;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.uranus.school.database.DatabaseScope;
import com.uranus.school.excel.ExcelErrors;
import com.uranus.school.excel.ExcelReader;
import com.uranus.school.excel.ExcelRow;
import com.uranus.school.excel.ExcelSheet;
import com.uranus.school.excel.ExcelWriter;
import com.uranus.school.masterdata.Teacher;
import com.uranus.school.masterdata.TeacherRepository;
import com.uranus.school.school.SchoolRepository;

/** 여러 교사에게 로그인 계정을 한 번에 발급한다. */
@Service
class AccountExcel {

	private static final String TEACHER = "교사";

	private static final String LOGIN_ID = "아이디";

	private static final ExcelSheet REQUEST = ExcelSheet.of("계정", ExcelSheet.required(TEACHER, 24),
			ExcelSheet.optional(LOGIN_ID, 24));

	private static final ExcelSheet RESULT = ExcelSheet.of("임시 비밀번호", ExcelSheet.optional(TEACHER, 24),
			ExcelSheet.optional("학교 코드", 16), ExcelSheet.optional(LOGIN_ID, 24),
			ExcelSheet.optional("임시 비밀번호", 24));

	private static final List<String> GUIDE = List.of("Uranus School 교사 계정 발급 양식", "",
			"계정이 없는 교사의 목록입니다. '아이디'를 채운 교사에게만 계정을 발급합니다.",
			"아이디는 영문, 숫자, 점, 밑줄, 하이픈으로 4~30자이며 대문자는 소문자로 바뀝니다.",
			"파일을 올리면 임시 비밀번호가 담긴 엑셀을 내려받습니다. 서버에는 임시 비밀번호가 남지 않으므로 이 파일을 다시 받을 수 없습니다.",
			"파일을 잃어버리면 교사별로 비밀번호를 초기화해 주세요.");

	private record Request(ExcelRow row, UUID teacherId, String teacherName, String loginId) {
	}

	private record Issue(Request request, String password, String hash) {
	}

	private final DatabaseScope scope;

	private final SchoolRepository schools;

	private final TeacherRepository teachers;

	private final AccountRepository accounts;

	private final Passwords passwords;

	AccountExcel(DatabaseScope scope, SchoolRepository schools, TeacherRepository teachers, AccountRepository accounts,
			Passwords passwords) {
		this.scope = scope;
		this.schools = schools;
		this.teachers = teachers;
		this.accounts = accounts;
		this.passwords = passwords;
	}

	ExcelWriter template(UUID schoolId) {
		List<Teacher> list = scope.school(schoolId, teachers::list);
		ExcelWriter writer = new ExcelWriter();
		writer.lines("안내", GUIDE);
		writer.table(REQUEST,
				list.stream()
					.filter(teacher -> teacher.active() && teacher.accountId() == null)
					.map(teacher -> List.of(teacher.displayName(), ""))
					.toList());
		return writer;
	}

	/** 오류가 하나라도 있으면 아무 계정도 만들지 않는다. */
	ExcelWriter issue(UUID schoolId, MultipartFile file) {
		ExcelErrors errors = new ExcelErrors();
		List<Request> requests;
		try (ExcelReader reader = ExcelReader.open(file, errors)) {
			List<ExcelRow> rows = reader.rows(REQUEST);
			requests = scope.school(schoolId, () -> read(schoolId, rows, errors));
		}
		errors.throwIfAny();
		// 해시는 일부러 느리게 만든 계산이라, DB 연결을 잡고 있지 않을 때 나눠서 계산한다.
		List<Issue> issues = requests.parallelStream().map(request -> {
			String password = passwords.temporary();
			return new Issue(request, password, passwords.hashNew(password));
		}).toList();
		String schoolCode = scope.school(schoolId, () -> {
			for (Issue issue : issues) {
				save(schoolId, issue, errors);
			}
			errors.throwIfAny();
			return schools.findById(schoolId).orElseThrow().code();
		});
		ExcelWriter writer = new ExcelWriter();
		writer.table(RESULT,
				issues.stream()
					.map(issue -> List.of(issue.request().teacherName(), schoolCode, issue.request().loginId(),
							issue.password()))
					.toList());
		return writer;
	}

	private List<Request> read(UUID schoolId, List<ExcelRow> rows, ExcelErrors errors) {
		Map<String, List<Teacher>> byName = new HashMap<>();
		teachers.list()
			.forEach(teacher -> byName.computeIfAbsent(key(teacher.displayName()), name -> new ArrayList<>())
				.add(teacher));
		Set<String> loginIds = accounts.list(schoolId).stream().map(AccountView::loginId).collect(Collectors.toSet());
		Set<UUID> seen = new HashSet<>();
		List<Request> requests = new ArrayList<>();
		for (ExcelRow row : rows) {
			String loginId = row.get(LOGIN_ID).toLowerCase(Locale.ROOT);
			if (loginId.isEmpty()) {
				continue;
			}
			String name = row.require(TEACHER, errors);
			if (!loginId.matches(AccountRequests.LOGIN_ID_PATTERN)) {
				errors.add(row, LOGIN_ID, "아이디는 영문, 숫자, 점, 밑줄, 하이픈으로 4~30자여야 합니다.");
			}
			else if (!loginIds.add(loginId)) {
				errors.add(row, LOGIN_ID, "이미 사용 중이거나 파일에 두 번 적은 아이디입니다: " + loginId);
			}
			if (name == null) {
				continue;
			}
			List<Teacher> found = byName.getOrDefault(key(name), List.of());
			if (found.size() != 1) {
				errors.add(row, TEACHER, found.isEmpty() ? "등록되지 않은 교사입니다: " + name
						: "이름이 같은 교사가 여러 명입니다. 앱에서 먼저 구분을 정해 주세요.");
				continue;
			}
			Teacher teacher = found.getFirst();
			if (teacher.accountId() != null || !seen.add(teacher.id())) {
				errors.add(row, TEACHER, "이미 계정이 있거나 파일에 두 번 적은 교사입니다.");
				continue;
			}
			requests.add(new Request(row, teacher.id(), teacher.displayName(), loginId));
		}
		return requests;
	}

	/** 파일을 읽은 뒤에 다른 관리자가 먼저 발급했을 수 있으므로 다시 확인한다. */
	private void save(UUID schoolId, Issue issue, ExcelErrors errors) {
		Request request = issue.request();
		var teacher = teachers.findForUpdate(request.teacherId());
		if (teacher.isEmpty() || teacher.get().accountId() != null) {
			errors.add(request.row(), TEACHER, "그사이 교사가 삭제되었거나 계정이 연결되었습니다.");
			return;
		}
		accounts.insert(schoolId, Role.TEACHER, request.loginId(), teacher.get().name(), issue.hash())
			.ifPresentOrElse(account -> teachers.linkAccount(request.teacherId(), account.id()),
					() -> errors.add(request.row(), LOGIN_ID, "이미 사용 중인 아이디입니다: " + request.loginId()));
	}

	private static String key(String name) {
		return name.replaceAll("\\s+", "");
	}

}
