package com.uranus.school.change;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.common.Person;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 보강. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class SubstitutionRepository {

	private static final String NAME = "t.name || coalesce('(' || t.label || ')', '')";

	private static final String SUBSTITUTIONS = """
			select sub.id, sub.block_id, coalesce(m.date, sub.date) as date, coalesce(m.period, b.period) as period, b.length,
			       array(select c.grade || '-' || c.number
			             from timetable_lesson_class lc join school_class c on c.id = lc.class_id
			             where lc.lesson_id = b.lesson_id order by c.grade, c.number) as classes,
			       (select string_agg(distinct su.name, ', ')
			        from timetable_section s join subject su on su.id = s.subject_id
			        join timetable_section_teacher st on st.section_id = s.id
			        where s.lesson_id = b.lesson_id and st.teacher_id = sub.teacher_id) as lesson,
			       sub.teacher_id, (select %1$s from teacher t where t.id = sub.teacher_id) as teacher,
			       sub.substitute_id, (select %1$s from teacher t where t.id = sub.substitute_id) as substitute,
			       sub.reason
			from substitution sub join timetable_block b on b.id = sub.block_id
			left join applied_move m on m.block_id = sub.block_id and m.original_date = sub.date
			""".formatted(NAME);

	private static final String ORDER = " order by date, period, sub.id";

	private final JdbcClient jdbc;

	SubstitutionRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 보강하는 수업. date는 주간 시간표대로라면 하는 날이다. */
	record Key(UUID blockId, LocalDate date) {
	}

	Optional<Key> key(UUID id) {
		return jdbc.sql("select block_id, date from substitution where id = :id").param("id", id).query(Key.class).optional();
	}

	boolean isActive(UUID teacherId) {
		return jdbc.sql("select exists (select from teacher where id = :id and active)")
			.param("id", teacherId)
			.query(Boolean.class)
			.single();
	}

	UUID insert(Substitution.Input input, String reason) {
		return jdbc.sql("""
				insert into substitution (block_id, date, teacher_id, substitute_id, reason)
				values (:blockId, :date, :teacherId, :substituteId, :reason) returning id
				""")
			.param("blockId", input.blockId())
			.param("date", input.date())
			.param("teacherId", input.teacherId())
			.param("substituteId", input.substituteId())
			.param("reason", reason)
			.query(UUID.class)
			.single();
	}

	void update(UUID id, UUID substituteId, String reason) {
		jdbc.sql("update substitution set substitute_id = :substituteId, reason = :reason where id = :id")
			.param("id", id)
			.param("substituteId", substituteId)
			.param("reason", reason)
			.update();
	}

	void delete(UUID id) {
		jdbc.sql("delete from substitution where id = :id").param("id", id).update();
	}

	Optional<Substitution> find(UUID id) {
		return jdbc.sql(SUBSTITUTIONS + "where sub.id = :id")
			.param("id", id)
			.query(SubstitutionRepository::substitution)
			.optional();
	}

	List<Substitution> list(LocalDate from, LocalDate to) {
		return jdbc.sql(SUBSTITUTIONS + "where coalesce(m.date, sub.date) between :from and :to" + ORDER)
			.param("from", from)
			.param("to", to)
			.query(SubstitutionRepository::substitution)
			.list();
	}

	/** 그 계정의 교사가 빠지거나 대신하는 보강. */
	List<Substitution> listOf(UUID accountId, LocalDate from, LocalDate to) {
		return jdbc.sql(SUBSTITUTIONS + """
				where coalesce(m.date, sub.date) between :from and :to
				  and (select id from teacher where account_id = :accountId) in (sub.teacher_id, sub.substitute_id)
				""" + ORDER)
			.param("accountId", accountId)
			.param("from", from)
			.param("to", to)
			.query(SubstitutionRepository::substitution)
			.list();
	}

	List<Substitution> listOfLesson(UUID blockId, LocalDate date) {
		return jdbc.sql(SUBSTITUTIONS + "where sub.block_id = :blockId and sub.date = :date" + ORDER)
			.param("blockId", blockId)
			.param("date", date)
			.query(SubstitutionRepository::substitution)
			.list();
	}

	/** 그 날 적용되는 시간표에 없는 수업의, 오늘 이후 보강. 다른 시간표를 공개하면 생긴다. */
	List<Substitution> orphans(UUID termId) {
		return jdbc.sql(SUBSTITUTIONS + """
				join timetable_lesson l on l.id = b.lesson_id
				join timetable own on own.id = l.timetable_id
				where own.term_id = :termId and coalesce(m.date, sub.date) >= :today
				  and own.id is distinct from applied_timetable(coalesce(m.date, sub.date))
				""" + ORDER)
			.param("termId", termId)
			.param("today", ChangeClock.today())
			.query(SubstitutionRepository::substitution)
			.list();
	}

	private static Substitution substitution(ResultSet rs, int row) throws SQLException {
		return new Substitution(rs.getObject("id", UUID.class), rs.getObject("block_id", UUID.class),
				rs.getObject("date", LocalDate.class), rs.getInt("period"), rs.getInt("length"),
				List.of((String[]) rs.getArray("classes").getArray()), rs.getString("lesson"),
				new Person(rs.getObject("teacher_id", UUID.class), rs.getString("teacher")),
				new Person(rs.getObject("substitute_id", UUID.class), rs.getString("substitute")),
				rs.getString("reason"));
	}

}
