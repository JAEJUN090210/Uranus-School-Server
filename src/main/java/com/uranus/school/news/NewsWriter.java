package com.uranus.school.news;

import java.util.UUID;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** 로그인한 사람이 한 일을 소식으로 남긴다. 그 일과 같은 트랜잭션에서 호출하므로 실패하면 소식도 남지 않는다. */
@Component
public class NewsWriter {

	private final NewsRepository news;

	NewsWriter(NewsRepository news) {
		this.news = news;
	}

	public void write(Kind kind, Audience audience, Detail detail) {
		Jwt jwt = (Jwt) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		news.insert(kind, CurrentAccount.from(jwt).id(), audience, detail);
	}

	/** 지운 공지는 아직 받지 않은 사람에게 알리지 않는다. */
	public void forgetNotice(UUID noticeId) {
		news.deleteNotice(noticeId);
	}

}
