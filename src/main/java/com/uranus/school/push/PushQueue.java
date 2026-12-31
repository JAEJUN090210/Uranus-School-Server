package com.uranus.school.push;

import java.util.Optional;
import java.util.UUID;

import tools.jackson.databind.json.JsonMapper;

import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 푸시로 보낼 소식의 대기열. 서버가 여러 대여도 같은 소식을 두 번 보내지 않는다. */
@Repository
class PushQueue {

	private final JdbcClient jdbc;

	private final JsonMapper json;

	PushQueue(JdbcClient jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	/** late는 보내기에 너무 늦은 소식이다. */
	record Job(UUID newsId, UUID schoolId, boolean late) {
	}

	record Item(UUID id, Kind kind, Detail detail) {
	}

	/** 꺼내면서 지우므로 보내다가 서버가 멈추면 남은 기기에는 가지 않는다. 플랫폼 범위에서 호출한다. */
	Optional<Job> claim() {
		return jdbc.sql("""
				delete from push_queue
				where news_id = (select news_id from push_queue order by created_at limit 1 for update skip locked)
				returning news_id, school_id, created_at < now() - interval '1 hour' as late
				""").query(Job.class).optional();
	}

	/** 그사이 지운 공지면 비어 있다. 학교 범위에서 호출한다. */
	Optional<Item> find(UUID newsId) {
		return jdbc.sql("select kind, detail from news where id = :id")
			.param("id", newsId)
			.query((rs, _) -> new Item(newsId, Kind.valueOf(rs.getString("kind")),
					json.readValue(rs.getString("detail"), Detail.class)))
			.optional();
	}

}
