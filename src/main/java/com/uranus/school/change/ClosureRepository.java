package com.uranus.school.change;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.common.ClassTarget;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 수업 삭제. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class ClosureRepository {

	private final JdbcClient jdbc;

	ClosureRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	Optional<UUID> termOf(LocalDate date) {
		return jdbc.sql("select id from term where :date between starts_on and ends_on")
			.param("date", date)
			.query(UUID.class)
			.optional();
	}

	/** 교시마다 시작하는 시각. */
	List<LocalTime> startsAt(UUID termId) {
		return jdbc.sql("select starts_at from term_period where term_id = :termId order by period")
			.param("termId", termId)
			.query(LocalTime.class)
			.list();
	}

	UUID insert(Closure.Input input, List<ClassTarget> targets) {
		UUID id = jdbc.sql("""
				insert into closure (date, first_period, last_period, whole_school, reason)
				values (:date, cast(:first as integer), cast(:last as integer), :wholeSchool, :reason) returning id
				""")
			.param("date", input.date())
			.param("first", input.firstPeriod())
			.param("last", input.lastPeriod())
			.param("wholeSchool", input.wholeSchool())
			.param("reason", input.reason().strip())
			.query(UUID.class)
			.single();
		targets.forEach(target -> jdbc.sql("""
				insert into closure_target (closure_id, grade, number) values (:id, :grade, cast(:number as integer))
				""")
			.param("id", id)
			.param("grade", target.grade())
			.param("number", target.number())
			.update());
		return id;
	}

	void delete(UUID id) {
		jdbc.sql("delete from closure where id = :id").param("id", id).update();
	}

	Optional<Closure> find(UUID id) {
		return query("c.id = :id", Map.of("id", id)).stream().findFirst();
	}

	List<Closure> list(LocalDate from, LocalDate to) {
		return query("c.date between :from and :to", Map.of("from", from, "to", to));
	}

	private List<Closure> query(String condition, Map<String, ?> params) {
		Map<UUID, List<ClassTarget>> targets = new HashMap<>();
		jdbc.sql("""
				select t.closure_id, t.grade, t.number from closure_target t join closure c on c.id = t.closure_id
				where %s order by t.grade, t.number nulls first
				""".formatted(condition))
			.params(params)
			.query(rs -> {
				targets.computeIfAbsent(rs.getObject("closure_id", UUID.class), _ -> new ArrayList<>())
					.add(new ClassTarget(rs.getInt("grade"), rs.getObject("number", Integer.class)));
			});
		return jdbc.sql("""
				select c.id, c.date, c.first_period, c.last_period, c.whole_school, c.reason from closure c
				where %s order by c.date, c.first_period nulls first, c.id
				""".formatted(condition)).params(params).query((rs, _) -> {
			UUID id = rs.getObject("id", UUID.class);
			return new Closure(id, rs.getObject("date", LocalDate.class), rs.getObject("first_period", Integer.class),
					rs.getObject("last_period", Integer.class), rs.getBoolean("whole_school"),
					targets.getOrDefault(id, List.of()), rs.getString("reason"));
		}).list();
	}

}
