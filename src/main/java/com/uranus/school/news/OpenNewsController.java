package com.uranus.school.news;

import java.util.List;

import com.uranus.school.open.OpenScope;
import com.uranus.school.viewing.Etags;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 외부 프로그램: 한 반의 학생이 받는 최근 하루의 소식. */
@RestController
class OpenNewsController {

	private final OpenScope scope;

	private final NewsRepository news;

	private final Etags etags;

	OpenNewsController(OpenScope scope, NewsRepository news, Etags etags) {
		this.scope = scope;
		this.news = news;
		this.etags = etags;
	}

	@GetMapping("/api/open/v1/news")
	ResponseEntity<List<News>> list(@RequestParam int grade, @RequestParam int number) {
		return etags.respond(scope.likeStudents(_ -> news.forClass(grade, number)
			.stream()
			.map(item -> new News(item.id(), item.kind(), item.createdAt(), item.detail().withoutPeople()))
			.toList()));
	}

}
