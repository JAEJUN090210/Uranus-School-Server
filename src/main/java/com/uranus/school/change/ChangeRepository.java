package com.uranus.school.change;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.change.Substitution.Person;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 날짜별 변경. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class ChangeRepository {

	private static final String NAME = "t.name || coalesce('(' || t.label || ')', '')";

	private static final String SUBSTITUTIONS = """
			select sub.id, sub.block_id, sub.date, b.period, b.length,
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
			""".formatted(NAME);

	private static final String ORDER = " order by sub.date, b.period, sub.id";

	private final JdbcClient jdbc;

	ChangeRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 같은 학기의 변경과 시간표 공개가 동시에 일어나지 않게 한다. */
	void lockTerm(LocalDate date) {
		jdbc.sql("select id from term where :date between starts_on and ends_on for update")
			.param("date", date)
			.query(UUID.class)
			.optional();
	}

	/** 그 날 실제로 하는 수업 하나. */
	record Target(UUID blockId, LocalDate date, int period, int length, UUID termId, LocalTime startsAt) {
	}

	Optional<Target> target(UUID blockId, LocalDate date) {
		return jdbc.sql("with daily as (" + DailyLessons.SQL + """
				)
				select daily.block_id, daily.date, daily.period, daily.length, daily.term_id, p.starts_at
				from daily join term_period p on p.term_id = daily.term_id and p.period = daily.period
				where daily.block_id = :blockId
				""")
			.param("from", date)
			.param("to", date)
			.param("blockId", blockId)
			.query(Target.class)
			.optional();
	}

	/** 시간표에 적힌 담당 교사인지. 보강하는 교사는 아니다. */
	boolean isOriginalTeacher(UUID blockId, UUID teacherId) {
		return jdbc.sql("""
				select exists (select from timetable_block b join timetable_section s on s.lesson_id = b.lesson_id
				               join timetable_section_teacher st on st.section_id = s.id
				               where b.id = :blockId and st.teacher_id = :teacherId)
				""").param("blockId", blockId).param("teacherId", teacherId).query(Boolean.class).single();
	}

	boolean isActive(UUID teacherId) {
		return jdbc.sql("select exists (select from teacher where id = :id and active)")
			.param("id", teacherId)
			.query(Boolean.class)
			.single();
	}

	/** 같은 시간에 그 교사가 하는 수업의 학급. 이동수업이면 여러 학급을 이어서 적는다. */
	Optional<String> lessonAtSameTime(UUID teacherId, Target target) {
		return jdbc.sql("with daily as (" + DailyLessons.SQL + """
				)
				select (select string_agg(c.grade || '-' || c.number, ', ' order by c.grade, c.number)
				        from timetable_lesson_class lc join school_class c on c.id = lc.class_id
				        where lc.lesson_id = daily.lesson_id)
				from daily
				where daily.period < :end and daily.period + daily.length > :start
				  and exists (select from timetable_section s, lateral %s x
				              where s.lesson_id = daily.lesson_id and x.teacher_id = :teacherId)
				limit 1
				""".formatted(DailyLessons.TEACHERS))
			.param("from", target.date())
			.param("to", target.date())
			.param("teacherId", teacherId)
			.param("start", target.period())
			.param("end", target.period() + target.length())
			.query(String.class)
			.optional();
	}

	boolean isUnavailable(UUID teacherId, Target target) {
		return jdbc.sql("""
				select exists (select from teacher_unavailable
				               where term_id = :termId and teacher_id = :teacherId
				                 and day = extract(isodow from cast(:date as date))
				                 and period >= :start and period < :end)
				""")
			.param("termId", target.termId())
			.param("teacherId", teacherId)
			.param("date", target.date())
			.param("start", target.period())
			.param("end", target.period() + target.length())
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
			.query(ChangeRepository::substitution)
			.optional();
	}

	List<Substitution> list(LocalDate from, LocalDate to) {
		return jdbc.sql(SUBSTITUTIONS + "where sub.date between :from and :to" + ORDER)
			.param("from", from)
			.param("to", to)
			.query(ChangeRepository::substitution)
			.list();
	}

	/** 그 계정의 교사가 빠지거나 대신하는 보강. */
	List<Substitution> listOf(UUID accountId, LocalDate from, LocalDate to) {
		return jdbc.sql(SUBSTITUTIONS + """
				where sub.date between :from and :to
				  and (select id from teacher where account_id = :accountId) in (sub.teacher_id, sub.substitute_id)
				""" + ORDER)
			.param("accountId", accountId)
			.param("from", from)
			.param("to", to)
			.query(ChangeRepository::substitution)
			.list();
	}

	/** 그 날 적용되는 시간표에 없는 수업의 보강. 다른 시간표를 공개하면 생긴다. */
	List<Substitution> orphans(UUID termId, LocalDate from) {
		return jdbc.sql(SUBSTITUTIONS + """
				join timetable_lesson l on l.id = b.lesson_id
				join timetable own on own.id = l.timetable_id
				where own.term_id = :termId and sub.date >= :from and own.id is distinct from (
				    select t.id from timetable t where t.term_id = :termId and t.effective_from <= sub.date
				    order by t.effective_from desc limit 1)
				""" + ORDER)
			.param("termId", termId)
			.param("from", from)
			.query(ChangeRepository::substitution)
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
