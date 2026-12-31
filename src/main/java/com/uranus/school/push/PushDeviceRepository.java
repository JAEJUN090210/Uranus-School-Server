package com.uranus.school.push;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 푸시 알림을 받을 기기. */
@Repository
public class PushDeviceRepository {

	private final JdbcClient jdbc;

	PushDeviceRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 받을 알림. 적어도 하나는 받아야 등록한다. */
	record Wanted(boolean timetable, boolean notice) {

		boolean none() {
			return !timetable && !notice;
		}

	}

	/** 소식 하나를 받을 기기. 교사로 연결되지 않은 관리자와 학생은 teacherId가 null이다. */
	record Recipient(String address, boolean student, UUID teacherId) {
	}

	/** 이미 등록한 기기면 반을 바꾼다. 플랫폼 범위에서 호출한다. */
	void saveStudent(String address, UUID schoolId, int grade, int number, Wanted wanted) {
		deleteUnused();
		jdbc.sql("""
				insert into push_device (address, school_id, grade, number, timetable, notice)
				values (:address, :schoolId, :grade, :number, :timetable, :notice)
				""" + REPLACE)
			.param("address", address)
			.param("schoolId", schoolId)
			.param("grade", grade)
			.param("number", number)
			.param("timetable", wanted.timetable())
			.param("notice", wanted.notice())
			.update();
	}

	/** 로그인이 끝났으면 등록하지 않고 false를 반환한다. 플랫폼 범위에서 호출한다. */
	boolean saveTeacher(String address, UUID sessionId, Wanted wanted) {
		deleteUnused();
		return jdbc.sql("""
				insert into push_device (address, school_id, session_id, timetable, notice)
				select :address, school_id, id, :timetable, :notice from auth_session
				where id = :sessionId and expires_at > now()
				""" + REPLACE)
			.param("address", address)
			.param("sessionId", sessionId)
			.param("timetable", wanted.timetable())
			.param("notice", wanted.notice())
			.update() == 1;
	}

	private static final String REPLACE = """
			on conflict (address) do update
			set school_id = excluded.school_id, session_id = excluded.session_id, grade = excluded.grade,
			    number = excluded.number, timetable = excluded.timetable, notice = excluded.notice, seen_at = now()
			""";

	/** 오래 열지 않은 앱은 지웠거나 더 쓰지 않는 것으로 본다. 다시 열면 앱이 새로 등록한다. */
	private void deleteUnused() {
		jdbc.sql("delete from push_device where seen_at < now() - interval '90 days'").update();
	}

	void delete(List<String> addresses) {
		if (!addresses.isEmpty()) {
			jdbc.sql("delete from push_device where address in (:addresses)").param("addresses", addresses).update();
		}
	}

	/** 학교 범위에서 호출한다. */
	public void deleteStudents() {
		jdbc.sql("delete from push_device where school_id = current_school_id() and session_id is null").update();
	}

	/** 받는 사람은 /news와 같다. 스스로 한 일은 본인에게 보내지 않는다. 학교 범위에서 호출한다. */
	List<Recipient> findRecipients(UUID newsId) {
		return jdbc.sql("""
				select d.address, d.session_id is null as student, t.id as teacher_id
				from news n
				join push_device d on d.school_id = n.school_id
				left join auth_session s on s.id = d.session_id and s.expires_at > now()
				left join account a on a.id = s.account_id and a.active
				left join teacher t on t.account_id = a.id
				where n.id = :newsId
				  and case when n.kind = 'NOTICE_POSTED' then d.notice else d.timetable end
				  and case when d.session_id is null
				      then n.to_students or d.grade::text = any (n.classes) or d.grade || '-' || d.number = any (n.classes)
				      else a.id <> n.actor_id and (n.to_teachers or (n.to_admins and a.role = 'SCHOOL_ADMIN')
				          or t.id = any (n.teacher_ids)) end
				""").param("newsId", newsId).query(Recipient.class).list();
	}

}
