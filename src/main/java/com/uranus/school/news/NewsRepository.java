package com.uranus.school.news;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import tools.jackson.databind.json.JsonMapper;

import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 소식. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class NewsRepository {

	/** 앱이 꺼져 있던 동안의 소식도 이만큼은 알려준다. */
	private static final Duration RECENT = Duration.ofDays(1);

	private static final Duration KEPT = Duration.ofDays(30);

	private static final String RECENT_NEWS = "select id, kind, detail, created_at from news where created_at > :since and ";

	private static final String ORDER = " order by created_at desc, id desc";

	private final JdbcClient jdbc;

	private final JsonMapper json;

	NewsRepository(JdbcClient jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	void insert(Kind kind, UUID actorId, Audience audience, Detail detail) {
		// 오래된 소식은 새 소식을 적을 때 함께 지운다.
		jdbc.sql("delete from news where created_at < :old").param("old", OffsetDateTime.now().minus(KEPT)).update();
		jdbc.sql("""
				with saved as (
				    insert into news (kind, actor_id, to_teachers, to_admins, to_students, teacher_ids, classes, detail)
				    values (:kind, :actorId, :teachers, :admins, :students, string_to_array(:teacherIds, ',')::uuid[],
				            string_to_array(:classes, ','), cast(:detail as jsonb))
				    returning id)
				insert into push_queue (news_id) select id from saved
				""")
			.param("kind", kind.name())
			.param("actorId", actorId)
			.param("teachers", audience.allTeachers())
			.param("admins", audience.admins())
			.param("students", audience.allStudents())
			.param("teacherIds", String.join(",", audience.teachers().stream().map(UUID::toString).toList()))
			.param("classes", String.join(",", audience.classes()))
			.param("detail", json.writeValueAsString(detail))
			.update();
	}

	void deleteNotice(UUID noticeId) {
		jdbc.sql("delete from news where kind = 'NOTICE_POSTED' and detail ->> 'noticeId' = :id")
			.param("id", noticeId.toString())
			.update();
	}

	/** 그 계정이 받을 소식. 스스로 한 일은 뺀다. */
	List<News> forAccount(UUID accountId, boolean admin) {
		return jdbc.sql(RECENT_NEWS + """
				actor_id <> :accountId and (to_teachers or (to_admins and :admin)
				    or (select id from teacher where account_id = :accountId) = any (teacher_ids))
				""" + ORDER)
			.param("since", OffsetDateTime.now().minus(RECENT))
			.param("accountId", accountId)
			.param("admin", admin)
			.query(this::news)
			.list();
	}

	List<News> forClass(int grade, int number) {
		return jdbc.sql(RECENT_NEWS + "(to_students or :grade = any (classes) or :class = any (classes))" + ORDER)
			.param("since", OffsetDateTime.now().minus(RECENT))
			.param("grade", String.valueOf(grade))
			.param("class", grade + "-" + number)
			.query(this::news)
			.list();
	}

	private News news(ResultSet rs, int row) throws SQLException {
		return new News(rs.getObject("id", UUID.class), Kind.valueOf(rs.getString("kind")),
				rs.getObject("created_at", OffsetDateTime.class), json.readValue(rs.getString("detail"), Detail.class));
	}

}
