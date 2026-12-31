package com.uranus.school.masterdata;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.uranus.school.common.ApiException;

/** 자료를 삭제하기 전에 어디에서 쓰고 있는지 찾는다. */
@Repository
class UsageRepository {

	/** "2026-1학기 1-2, 1-3 수학" 형식의 수업 이름. */
	private static final String LESSON_USAGE = """
			select t.school_year || '-' || t.semester || '학기 '
			    || (select string_agg(c.grade || '-' || c.number, ', ' order by c.grade, c.number)
			        from lesson_class lc join school_class c on c.id = lc.class_id where lc.lesson_id = l.id)
			    || ' ' || coalesce(l.name, (select string_agg(s.name, ', ' order by ls.position)
			        from lesson_section ls join subject s on s.id = ls.subject_id where ls.lesson_id = l.id))
			from lesson l join term t on t.id = l.term_id
			""";

	private final JdbcClient jdbc;

	UsageRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	void requireSubjectUnused(UUID id) {
		requireNone(id, LESSON_USAGE
				+ "where exists (select from lesson_section ls where ls.lesson_id = l.id and ls.subject_id = :id)" + """
						 union all
						select '시간표 ' || tt.name from timetable tt where exists (
						    select from timetable_section s join timetable_lesson tl on tl.id = s.lesson_id
						    where tl.timetable_id = tt.id and s.subject_id = :id)
						union all
						select to_char(m.date, 'YYYY-MM-DD') || ' 보강' from makeup m where m.subject_id = :id
						union all
						select to_char(r.date, 'YYYY-MM-DD') || ' 보강 신청' from change_request r where r.subject_id = :id
						""");
	}

	void requireRoomUnused(UUID id) {
		requireNone(id, LESSON_USAGE
				+ "where exists (select from lesson_section ls where ls.lesson_id = l.id and ls.room_id = :id)" + """
						 union all
						select t.school_year || '-' || t.semester || '학기 ' || c.grade || '-' || c.number || ' 학급 교실'
						from school_class c join term t on t.id = c.term_id where c.home_room_id = :id
						union all
						select '시간표 ' || tt.name from timetable tt where exists (
						    select from timetable_section s join timetable_lesson tl on tl.id = s.lesson_id
						    where tl.timetable_id = tt.id and s.room_id = :id)
						union all
						select to_char(m.date, 'YYYY-MM-DD') || ' 보강' from makeup m where m.room_id = :id
						union all
						select to_char(r.date, 'YYYY-MM-DD') || ' 보강 신청' from change_request r where r.room_id = :id
						""");
	}

	void requireTeacherUnused(UUID id) {
		requireNone(id, LESSON_USAGE + """
				where exists (select from lesson_section ls join lesson_section_teacher st on st.section_id = ls.id
				              where ls.lesson_id = l.id and st.teacher_id = :id)
				union all
				select '로그인 계정 ' || a.login_id from teacher t join account a on a.id = t.account_id where t.id = :id
				union all
				select '시간표 ' || tt.name from timetable tt where exists (
				    select from timetable_section_teacher st join timetable_section s on s.id = st.section_id
				    join timetable_lesson tl on tl.id = s.lesson_id where tl.timetable_id = tt.id and st.teacher_id = :id)
				union all
				select to_char(sub.date, 'YYYY-MM-DD') || ' 대강' from substitution sub where sub.substitute_id = :id
				union all
				select to_char(m.date, 'YYYY-MM-DD') || ' 보강' from makeup m where m.teacher_id = :id
				""");
	}

	void requireClassUnused(UUID id) {
		requireNone(id, LESSON_USAGE
				+ "where exists (select from lesson_class lc where lc.lesson_id = l.id and lc.class_id = :id)" + """
						 union all
						select '시간표 ' || tt.name from timetable tt where exists (
						    select from timetable_lesson_class lc join timetable_lesson tl on tl.id = lc.lesson_id
						    where tl.timetable_id = tt.id and lc.class_id = :id)
						union all
						select to_char(m.date, 'YYYY-MM-DD') || ' 보강' from makeup m where m.class_id = :id
						union all
						select to_char(r.date, 'YYYY-MM-DD') || ' 보강 신청' from change_request r where r.class_id = :id
						""");
	}

	void requireTermUnused(UUID id) {
		requireNone(id, """
				(select grade || '-' || number || ' 학급' from school_class where term_id = :id order by grade, number)
				union all
				(select '시간표 ' || name from timetable where term_id = :id order by name)
				union all
				(select '공지 ' || title from notice where term_id = :id order by created_at)
				""");
	}

	private void requireNone(UUID id, String sql) {
		List<String> usages = jdbc.sql(sql).param("id", id).query(String.class).list();
		if (!usages.isEmpty()) {
			throw ApiException.inUse(usages);
		}
	}

}
