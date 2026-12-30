package com.uranus.school.masterdata;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SubjectRepository {

	private final JdbcClient jdbc;

	SubjectRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Subject> list() {
		return jdbc.sql("select id, name, short_name from subject order by name").query(Subject.class).list();
	}

	Subject insert(Subject.Input input) {
		return jdbc.sql("""
				insert into subject (name, short_name) values (:name, :shortName) returning id, name, short_name
				""")
			.param("name", input.name().strip())
			.param("shortName", input.shortName().strip())
			.query(Subject.class)
			.single();
	}

	Optional<Subject> update(UUID id, Subject.Input input) {
		return jdbc.sql("""
				update subject set name = :name, short_name = :shortName where id = :id returning id, name, short_name
				""")
			.param("id", id)
			.param("name", input.name().strip())
			.param("shortName", input.shortName().strip())
			.query(Subject.class)
			.optional();
	}

	boolean delete(UUID id) {
		return jdbc.sql("delete from subject where id = :id").param("id", id).update() == 1;
	}

}
