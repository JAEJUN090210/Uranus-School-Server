package com.uranus.school.masterdata;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** DatabaseScope 안에서 호출해야 한다. */
@Repository
public class TeacherRepository {

	private final JdbcClient jdbc;

	TeacherRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private record Row(UUID id, String name, String label, boolean active, UUID accountId) {

		Teacher with(List<UUID> subjectIds) {
			return new Teacher(id, name, label, active, accountId, subjectIds);
		}

	}

	public List<Teacher> list() {
		Map<UUID, List<UUID>> subjects = new HashMap<>();
		jdbc.sql("""
				select ts.teacher_id, ts.subject_id
				from teacher_subject ts join subject s on s.id = ts.subject_id order by s.name
				""").query(rs -> {
			subjects.computeIfAbsent(rs.getObject(1, UUID.class), id -> new ArrayList<>())
				.add(rs.getObject(2, UUID.class));
		});
		return jdbc.sql("select id, name, label, active, account_id from teacher order by name, label, id")
			.query(Row.class)
			.stream()
			.map(row -> row.with(subjects.getOrDefault(row.id(), List.of())))
			.toList();
	}

	public Optional<Teacher> findForUpdate(UUID id) {
		return jdbc.sql("select id, name, label, active, account_id from teacher where id = :id for update")
			.param("id", id)
			.query(Row.class)
			.optional()
			.map(row -> row.with(jdbc.sql("""
					select ts.subject_id from teacher_subject ts join subject s on s.id = ts.subject_id
					where ts.teacher_id = :id order by s.name
					""").param("id", id).query(UUID.class).list()));
	}

	UUID insert(Teacher.Input input) {
		UUID id = jdbc.sql("insert into teacher (name, label, active) values (:name, cast(:label as text), :active) returning id")
			.param("name", input.name().strip())
			.param("label", label(input))
			.param("active", input.active())
			.query(UUID.class)
			.single();
		replaceSubjects(id, input.subjectIds());
		return id;
	}

	void update(UUID id, Teacher.Input input) {
		jdbc.sql("update teacher set name = :name, label = cast(:label as text), active = :active where id = :id")
			.param("id", id)
			.param("name", input.name().strip())
			.param("label", label(input))
			.param("active", input.active())
			.update();
		replaceSubjects(id, input.subjectIds());
	}

	private static String label(Teacher.Input input) {
		return input.label() == null || input.label().isBlank() ? null : input.label().strip();
	}

	private void replaceSubjects(UUID id, List<UUID> subjectIds) {
		jdbc.sql("delete from teacher_subject where teacher_id = :id").param("id", id).update();
		for (UUID subjectId : new LinkedHashSet<>(subjectIds)) {
			jdbc.sql("insert into teacher_subject (teacher_id, subject_id) values (:id, :subjectId)")
				.param("id", id)
				.param("subjectId", subjectId)
				.update();
		}
	}

	public void linkAccount(UUID id, UUID accountId) {
		jdbc.sql("update teacher set account_id = cast(:accountId as uuid) where id = :id")
			.param("id", id)
			.param("accountId", accountId)
			.update();
	}

	void delete(UUID id) {
		jdbc.sql("delete from teacher where id = :id").param("id", id).update();
	}

}
