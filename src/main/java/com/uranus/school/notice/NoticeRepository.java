package com.uranus.school.notice;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.common.ClassTarget;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 공지사항. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class NoticeRepository {

	private static final String ORDER = " order by n.pinned desc, n.created_at desc, n.id desc";

	private final JdbcClient jdbc;

	NoticeRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	record Key(UUID termId, UUID authorId, boolean pinned) {
	}

	Optional<Key> key(UUID id) {
		return jdbc.sql("select term_id, author_id, pinned from notice where id = :id")
			.param("id", id)
			.query(Key.class)
			.optional();
	}

	Optional<Notice> find(UUID id, UUID reader) {
		return query("n.id = :id", Map.of("id", id), reader, true).stream().findFirst();
	}

	List<Notice> list(UUID termId, UUID reader) {
		return query("n.term_id = :termId", Map.of("termId", termId), reader, true);
	}

	/** 그 반의 학생에게 보이는 공지. */
	List<Notice> listFor(UUID termId, int grade, int number) {
		return query("""
				n.term_id = :termId and (n.whole_school or exists (
				    select from notice_target t
				    where t.notice_id = n.id and t.grade = :grade and (t.number is null or t.number = :number)))
				""", Map.of("termId", termId, "grade", grade, "number", number), null, false);
	}

	/** 교사 자료와 연결된 작성자는 교사 이름을 쓴다. withLabel이면 동명이인을 구분하는 말을 붙인다. */
	private List<Notice> query(String condition, Map<String, ?> params, UUID reader, boolean withLabel) {
		Map<UUID, List<ClassTarget>> targets = new HashMap<>();
		jdbc.sql("""
				select x.notice_id, x.grade, x.number from notice_target x join notice n on n.id = x.notice_id
				where %s order by x.grade, x.number nulls first
				""".formatted(condition))
			.params(params)
			.query(rs -> {
				targets.computeIfAbsent(rs.getObject("notice_id", UUID.class), key -> new ArrayList<>())
					.add(new ClassTarget(rs.getInt("grade"), rs.getObject("number", Integer.class)));
			});
		String name = withLabel ? "t.name || coalesce('(' || t.label || ')', '')" : "t.name";
		return jdbc.sql("""
				select n.id, n.title, n.body, coalesce(%s, a.name) as author, n.author_id, n.whole_school, n.pinned,
				       n.created_at, n.edited_at
				from notice n join account a on a.id = n.author_id left join teacher t on t.account_id = a.id
				where %s
				""".formatted(name, condition) + ORDER).params(params).query((rs, _) -> {
			UUID id = rs.getObject("id", UUID.class);
			return new Notice(id, rs.getString("title"), rs.getString("body"), rs.getString("author"),
					rs.getObject("author_id", UUID.class).equals(reader), rs.getBoolean("whole_school"),
					targets.getOrDefault(id, List.of()), rs.getBoolean("pinned"),
					rs.getObject("created_at", OffsetDateTime.class), rs.getObject("edited_at", OffsetDateTime.class));
		}).list();
	}

	UUID insert(UUID termId, UUID authorId, String title, String body, boolean wholeSchool, List<ClassTarget> targets) {
		UUID id = jdbc.sql("""
				insert into notice (term_id, author_id, title, body, whole_school)
				values (:termId, :authorId, :title, :body, :wholeSchool) returning id
				""")
			.param("termId", termId)
			.param("authorId", authorId)
			.param("title", title)
			.param("body", body)
			.param("wholeSchool", wholeSchool)
			.query(UUID.class)
			.single();
		insertTargets(id, targets);
		return id;
	}

	void update(UUID id, String title, String body, boolean wholeSchool, List<ClassTarget> targets) {
		jdbc.sql("""
				update notice set title = :title, body = :body, whole_school = :wholeSchool, edited_at = now()
				where id = :id
				""")
			.param("id", id)
			.param("title", title)
			.param("body", body)
			.param("wholeSchool", wholeSchool)
			.update();
		jdbc.sql("delete from notice_target where notice_id = :id").param("id", id).update();
		insertTargets(id, targets);
	}

	private void insertTargets(UUID id, List<ClassTarget> targets) {
		targets.forEach(target -> jdbc.sql("""
				insert into notice_target (notice_id, grade, number) values (:id, :grade, cast(:number as integer))
				""")
			.param("id", id)
			.param("grade", target.grade())
			.param("number", target.number())
			.update());
	}

	int countPinned(UUID termId) {
		return jdbc.sql("select count(*) from notice where term_id = :termId and pinned")
			.param("termId", termId)
			.query(Integer.class)
			.single();
	}

	void pin(UUID id, boolean pinned) {
		jdbc.sql("update notice set pinned = :pinned where id = :id").param("id", id).param("pinned", pinned).update();
	}

	void delete(UUID id) {
		jdbc.sql("delete from notice where id = :id").param("id", id).update();
	}

}
