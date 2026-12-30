package com.uranus.school.masterdata;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RoomRepository {

	private final JdbcClient jdbc;

	RoomRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public List<Room> list() {
		return jdbc.sql("select id, name, type from room order by name").query(Room.class).list();
	}

	Room insert(Room.Input input) {
		return jdbc.sql("insert into room (name, type) values (:name, :type) returning id, name, type")
			.param("name", input.name().strip())
			.param("type", input.type().strip())
			.query(Room.class)
			.single();
	}

	Optional<Room> update(UUID id, Room.Input input) {
		return jdbc.sql("update room set name = :name, type = :type where id = :id returning id, name, type")
			.param("id", id)
			.param("name", input.name().strip())
			.param("type", input.type().strip())
			.query(Room.class)
			.optional();
	}

	boolean delete(UUID id) {
		return jdbc.sql("delete from room where id = :id").param("id", id).update() == 1;
	}

}
