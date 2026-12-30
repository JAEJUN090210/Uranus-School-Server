package com.uranus.school.school;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** DatabaseScope 안에서 호출해야 한다. */
@Repository
public class SchoolRepository {

	private final JdbcClient jdbc;

	SchoolRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<School> findById(UUID id) {
		return jdbc.sql("select id, name, code from school where id = :id")
			.param("id", id)
			.query(School.class)
			.optional();
	}

	public Optional<School> findByCode(String code) {
		return jdbc.sql("select id, name, code from school where code = :code")
			.param("code", code)
			.query(School.class)
			.optional();
	}

	List<School> findAll() {
		return jdbc.sql("select id, name, code from school order by name, created_at").query(School.class).list();
	}

	School insert(String name, String code) {
		return jdbc.sql("insert into school (name, code) values (:name, :code) returning id, name, code")
			.param("name", name)
			.param("code", code)
			.query(School.class)
			.single();
	}

	public SchoolSettings settings(UUID id) {
		return jdbc.sql("""
				select teacher_name_visibility, swap_approval, max_daily_lessons, max_consecutive_lessons
				from school where id = :id
				""").param("id", id).query(SchoolSettings.class).single();
	}

	void updateSettings(UUID id, SchoolSettings settings) {
		jdbc.sql("""
				update school
				set teacher_name_visibility = :visibility, swap_approval = :approval,
				    max_daily_lessons = :daily, max_consecutive_lessons = :consecutive
				where id = :id
				""")
			.param("id", id)
			.param("visibility", settings.teacherNameVisibility().name())
			.param("approval", settings.swapApproval().name())
			.param("daily", settings.maxDailyLessons())
			.param("consecutive", settings.maxConsecutiveLessons())
			.update();
	}

	Optional<School> updateCode(UUID id, String code) {
		return jdbc.sql("update school set code = :code where id = :id returning id, name, code")
			.param("id", id)
			.param("code", code)
			.query(School.class)
			.optional();
	}

}
