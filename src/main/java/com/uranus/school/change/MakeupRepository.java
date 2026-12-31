package com.uranus.school.change;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.common.Person;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 보강. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class MakeupRepository {

	private static final String MAKEUPS = """
			select m.id, m.date, m.period, m.length, c.grade || '-' || c.number as school_class, su.name as lesson,
			       m.teacher_id, t.name || coalesce('(' || t.label || ')', '') as teacher, r.name as room, m.reason
			from makeup m
			join school_class c on c.id = m.class_id
			join subject su on su.id = m.subject_id
			join teacher t on t.id = m.teacher_id
			left join room r on r.id = m.room_id
			where\s""";

	private static final String ORDER = " order by m.date, m.period, c.grade, c.number";

	private final JdbcClient jdbc;

	MakeupRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<UUID> classOf(UUID termId, int grade, int number) {
		return jdbc.sql("select id from school_class where term_id = :termId and grade = :grade and number = :number")
			.param("termId", termId)
			.param("grade", grade)
			.param("number", number)
			.query(UUID.class)
			.optional();
	}

	UUID insert(UUID classId, Makeup.Input input, String reason) {
		return jdbc.sql("""
				insert into makeup (date, period, length, class_id, subject_id, teacher_id, room_id, reason)
				values (:date, :period, :length, :classId, :subjectId, :teacherId, cast(:roomId as uuid), :reason)
				returning id
				""")
			.param("date", input.date())
			.param("period", input.period())
			.param("length", input.lastPeriod() - input.period() + 1)
			.param("classId", classId)
			.param("subjectId", input.subjectId())
			.param("teacherId", input.teacherId())
			.param("roomId", input.roomId())
			.param("reason", reason)
			.query(UUID.class)
			.single();
	}

	void delete(UUID id) {
		jdbc.sql("delete from makeup where id = :id").param("id", id).update();
	}

	Optional<Makeup> find(UUID id) {
		return query("m.id = :id", Map.of("id", id)).stream().findFirst();
	}

	List<Makeup> list(LocalDate from, LocalDate to) {
		return query("m.date between :from and :to", Map.of("from", from, "to", to));
	}

	List<Makeup> listOf(UUID accountId, LocalDate from, LocalDate to) {
		return query("m.date between :from and :to and t.account_id = :accountId",
				Map.of("from", from, "to", to, "accountId", accountId));
	}

	/** 오늘 이후의 보강. */
	List<Makeup> upcoming(UUID termId) {
		return query("c.term_id = :termId and m.date >= :today", Map.of("termId", termId, "today", ChangeClock.today()));
	}

	private List<Makeup> query(String condition, Map<String, ?> params) {
		return jdbc.sql(MAKEUPS + condition + ORDER).params(params).query(MakeupRepository::makeup).list();
	}

	private static Makeup makeup(ResultSet rs, int row) throws SQLException {
		return new Makeup(rs.getObject("id", UUID.class), rs.getObject("date", LocalDate.class), rs.getInt("period"),
				rs.getInt("length"), rs.getString("school_class"), rs.getString("lesson"),
				new Person(rs.getObject("teacher_id", UUID.class), rs.getString("teacher")), rs.getString("room"),
				rs.getString("reason"));
	}

}
