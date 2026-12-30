package com.uranus.school.news;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import com.uranus.school.account.Role;
import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.masterdata.SchoolScope;
import com.uranus.school.viewing.Etags;
import com.uranus.school.viewing.StudentAccess;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 최근 하루의 소식. 앱이 1분마다 확인하고 처음 보는 것만 알린다. 어디까지 받았는지 서버에 저장하지 않으므로
 * 학생의 기기를 등록하지 않아도 된다.
 */
@RestController
@RequestMapping("/api/v1")
class NewsController {

	private final SchoolScope scope;

	private final StudentAccess access;

	private final NewsRepository news;

	private final Etags etags;

	NewsController(SchoolScope scope, StudentAccess access, NewsRepository news, Etags etags) {
		this.scope = scope;
		this.access = access;
		this.news = news;
		this.etags = etags;
	}

	@GetMapping("/teacher/news")
	ResponseEntity<List<News>> forTeachers(@AuthenticationPrincipal Jwt jwt) {
		CurrentAccount account = CurrentAccount.from(jwt);
		return etags.respond(scope.call(() -> news.forAccount(account.id(), account.role() == Role.SCHOOL_ADMIN)));
	}

	@GetMapping("/student/news")
	ResponseEntity<List<News>> forStudents(@RequestHeader(StudentAccess.SCHOOL_CODE) String code,
			@RequestParam int grade, @RequestParam int number, HttpServletRequest request) {
		return etags.respond(access.inSchool(code, request,
				school -> news.forClass(grade, number)
					.stream()
					.map(item -> new News(item.id(), item.kind(), item.createdAt(), item.detail().withoutPeople()))
					.toList()));
	}

}
