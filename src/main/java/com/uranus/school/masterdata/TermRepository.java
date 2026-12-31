package com.uranus.school.masterdata;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ClassTarget;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.uranus.school.masterdata.Schedule.GradeDays;
import com.uranus.school.masterdata.Schedule.Period;

/** 학기와 학기에 딸린 일과, 학급, 교사 조건. */
@Repository
public class TermRepository {

	private static final String TERM_COLUMNS = "id, school_year, semester, starts_on, ends_on";

	private static final String CLASS_COLUMNS = "id, grade, number, home_room_id";

	private final JdbcClient jdbc;

	TermRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	List<Term> list() {
		return jdbc.sql("select " + TERM_COLUMNS + " from term order by starts_on desc").query(Term.class).list();
	}

	public Optional<Term> find(UUID id) {
		return jdbc.sql("select " + TERM_COLUMNS + " from term where id = :id")
			.param("id", id)
			.query(Term.class)
			.optional();
	}

	/** 그 날이 속한 학기, 없으면 다가올 학기, 그것도 없으면 가장 최근 학기. */
	public Optional<UUID> nearest(LocalDate date) {
		return jdbc.sql("""
				select id from term
				order by case when :date between starts_on and ends_on then 0 when starts_on > :date then 1 else 2 end,
				         abs(starts_on - :date)
				limit 1
				""").param("date", date).query(UUID.class).optional();
	}

	/** 같은 학기의 자료를 동시에 바꾸지 못하도록 학기 행을 잠근다. */
	public Optional<Term> findForUpdate(UUID id) {
		return jdbc.sql("select " + TERM_COLUMNS + " from term where id = :id for update")
			.param("id", id)
			.query(Term.class)
			.optional();
	}

	Term insert(Term.Input input) {
		return jdbc.sql("""
				insert into term (school_year, semester, starts_on, ends_on)
				values (:schoolYear, :semester, :startsOn, :endsOn) returning\s""" + TERM_COLUMNS)
			.param("schoolYear", input.schoolYear())
			.param("semester", input.semester())
			.param("startsOn", input.startsOn())
			.param("endsOn", input.endsOn())
			.query(Term.class)
			.single();
	}

	Term update(UUID id, Term.Input input) {
		return jdbc.sql("""
				update term set school_year = :schoolYear, semester = :semester, starts_on = :startsOn, ends_on = :endsOn
				where id = :id returning\s""" + TERM_COLUMNS)
			.param("id", id)
			.param("schoolYear", input.schoolYear())
			.param("semester", input.semester())
			.param("startsOn", input.startsOn())
			.param("endsOn", input.endsOn())
			.query(Term.class)
			.single();
	}

	void delete(UUID id) {
		jdbc.sql("delete from term where id = :id").param("id", id).update();
	}

	public Schedule schedule(UUID termId) {
		List<Period> periods = jdbc
			.sql("select starts_at, ends_at from term_period where term_id = :termId order by period")
			.param("termId", termId)
			.query((rs, row) -> new Period(rs.getObject(1, LocalTime.class), rs.getObject(2, LocalTime.class)))
			.list();
		Map<Integer, List<Integer>> days = new TreeMap<>();
		jdbc.sql("select grade, periods from term_grade_day where term_id = :termId order by grade, day")
			.param("termId", termId)
			.query(rs -> {
				days.computeIfAbsent(rs.getInt(1), grade -> new ArrayList<>()).add(rs.getInt(2));
			});
		return new Schedule(periods,
				days.entrySet().stream().map(entry -> new GradeDays(entry.getKey(), entry.getValue())).toList());
	}

	void replaceSchedule(UUID termId, Schedule schedule) {
		jdbc.sql("delete from term_period where term_id = :termId").param("termId", termId).update();
		jdbc.sql("delete from term_grade_day where term_id = :termId").param("termId", termId).update();
		for (int i = 0; i < schedule.periods().size(); i++) {
			jdbc.sql("""
					insert into term_period (term_id, period, starts_at, ends_at)
					values (:termId, :period, :startsAt, :endsAt)
					""")
				.param("termId", termId)
				.param("period", i + 1)
				.param("startsAt", schedule.periods().get(i).startsAt())
				.param("endsAt", schedule.periods().get(i).endsAt())
				.update();
		}
		for (GradeDays grade : schedule.grades()) {
			for (int day = 1; day <= 5; day++) {
				jdbc.sql("""
						insert into term_grade_day (term_id, grade, day, periods)
						values (:termId, :grade, :day, :periods)
						""")
					.param("termId", termId)
					.param("grade", grade.grade())
					.param("day", day)
					.param("periods", grade.periodsByDay().get(day - 1))
					.update();
			}
		}
	}

	public List<SchoolClass> classes(UUID termId) {
		return jdbc.sql("select " + CLASS_COLUMNS + " from school_class where term_id = :termId order by grade, number")
			.param("termId", termId)
			.query(SchoolClass.class)
			.list();
	}

	/** 학기에 있는 학년과 반인지 확인한다. 학년 전체가 있으면 그 학년의 반은 뺀다. */
	public List<ClassTarget> requireTargets(UUID termId, List<ClassTarget> targets, String emptyMessage) {
		if (targets.isEmpty()) {
			throw ApiException.invalid(emptyMessage);
		}
		List<SchoolClass> classes = classes(termId);
		for (ClassTarget target : targets) {
			if (classes.stream()
				.noneMatch(item -> item.grade() == target.grade()
						&& (target.number() == null || item.number() == target.number()))) {
				throw ApiException.invalid("이번 학기에 없는 학년이나 반입니다.");
			}
		}
		return targets.stream()
			.distinct()
			.filter(target -> target.number() == null || !targets.contains(new ClassTarget(target.grade(), null)))
			.toList();
	}

	SchoolClass insertClass(UUID termId, SchoolClass.Input input) {
		return jdbc.sql("""
				insert into school_class (term_id, grade, number, home_room_id)
				values (:termId, :grade, :number, cast(:homeRoomId as uuid)) returning\s""" + CLASS_COLUMNS)
			.param("termId", termId)
			.param("grade", input.grade())
			.param("number", input.number())
			.param("homeRoomId", input.homeRoomId())
			.query(SchoolClass.class)
			.single();
	}

	Optional<SchoolClass> updateClass(UUID termId, UUID id, SchoolClass.Input input) {
		return jdbc.sql("""
				update school_class set grade = :grade, number = :number, home_room_id = cast(:homeRoomId as uuid)
				where id = :id and term_id = :termId returning\s""" + CLASS_COLUMNS)
			.param("id", id)
			.param("termId", termId)
			.param("grade", input.grade())
			.param("number", input.number())
			.param("homeRoomId", input.homeRoomId())
			.query(SchoolClass.class)
			.optional();
	}

	boolean deleteClass(UUID termId, UUID id) {
		return jdbc.sql("delete from school_class where id = :id and term_id = :termId")
			.param("id", id)
			.param("termId", termId)
			.update() == 1;
	}

	/** 조건을 따로 정한 교사만 반환한다. */
	public List<TeacherCondition> teacherConditions(UUID termId) {
		record Limit(UUID teacherId, Integer daily, Integer consecutive) {
		}
		Map<UUID, List<Slot>> unavailable = new HashMap<>();
		jdbc.sql("""
				select teacher_id, day, period from teacher_unavailable where term_id = :termId order by day, period
				""").param("termId", termId).query(rs -> {
			unavailable.computeIfAbsent(rs.getObject(1, UUID.class), id -> new ArrayList<>())
				.add(new Slot(rs.getInt(2), rs.getInt(3)));
		});
		return jdbc.sql("""
				select t.id as teacher_id, l.max_daily_lessons as daily, l.max_consecutive_lessons as consecutive
				from teacher t left join teacher_limit l on l.teacher_id = t.id and l.term_id = :termId
				where l.teacher_id is not null
				   or exists (select from teacher_unavailable u where u.teacher_id = t.id and u.term_id = :termId)
				order by t.name, t.id
				""")
			.param("termId", termId)
			.query(Limit.class)
			.stream()
			.map(limit -> new TeacherCondition(limit.teacherId(), limit.daily(), limit.consecutive(),
					unavailable.getOrDefault(limit.teacherId(), List.of())))
			.toList();
	}

	void replaceTeacherCondition(UUID termId, TeacherCondition condition) {
		for (String table : List.of("teacher_limit", "teacher_unavailable")) {
			jdbc.sql("delete from " + table + " where term_id = :termId and teacher_id = :teacherId")
				.param("termId", termId)
				.param("teacherId", condition.teacherId())
				.update();
		}
		if (condition.maxDailyLessons() != null || condition.maxConsecutiveLessons() != null) {
			jdbc.sql("""
					insert into teacher_limit (term_id, teacher_id, max_daily_lessons, max_consecutive_lessons)
					values (:termId, :teacherId, cast(:daily as integer), cast(:consecutive as integer))
					""")
				.param("termId", termId)
				.param("teacherId", condition.teacherId())
				.param("daily", condition.maxDailyLessons())
				.param("consecutive", condition.maxConsecutiveLessons())
				.update();
		}
		for (Slot slot : new LinkedHashSet<>(condition.unavailable())) {
			jdbc.sql("""
					insert into teacher_unavailable (term_id, teacher_id, day, period)
					values (:termId, :teacherId, :day, :period)
					""")
				.param("termId", termId)
				.param("teacherId", condition.teacherId())
				.param("day", slot.day())
				.param("period", slot.period())
				.update();
		}
	}

}
