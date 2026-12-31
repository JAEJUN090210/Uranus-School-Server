package com.uranus.school.change;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.change.ChangeRequest.Kind;
import com.uranus.school.change.Swap.Status;
import com.uranus.school.common.Person;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 대강과 보강의 신청. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class ChangeRequestRepository {

	private static final String PENDING = "r.status in ('PEER_PENDING', 'ADMIN_PENDING')";

	private static final String NAME = "t.name || coalesce('(' || t.label || ')', '')";

	private static final String REQUESTS = """
			select r.id, r.kind,
			       case when %1$s and r.expires_at <= now() then 'EXPIRED'
			            when r.status = 'APPLIED' and num_nonnulls(r.substitution_id, r.makeup_id) = 0 then 'CANCELLED'
			            else r.status end as status,
			       r.requester_id, (select %2$s from teacher t where t.id = r.requester_id) as requester,
			       r.substitute_id, (select %2$s from teacher t where t.id = r.substitute_id) as substitute,
			       coalesce(m.date, r.date) as date, coalesce(m.period, b.period, r.period) as period,
			       coalesce(b.length, r.length) as length,
			       array(select c.grade || '-' || c.number from school_class c
			             where c.id = r.class_id or c.id in (
			                 select lc.class_id from timetable_lesson_class lc where lc.lesson_id = b.lesson_id)
			             order by c.grade, c.number) as classes,
			       coalesce((select su.name from subject su where su.id = r.subject_id),
			                (select string_agg(distinct su.name, ', ')
			                 from timetable_section s join subject su on su.id = s.subject_id
			                 join timetable_section_teacher st on st.section_id = s.id
			                 where s.lesson_id = b.lesson_id and st.teacher_id = r.requester_id)) as lesson,
			       (select name from room where id = r.room_id) as room, r.reason, r.note, r.created_at, r.expires_at
			from change_request r
			left join timetable_block b on b.id = r.block_id
			left join applied_move m on m.block_id = r.block_id and m.original_date = r.date
			where\s""".formatted(PENDING, NAME);

	private static final String ORDER = " order by r.created_at desc, r.id";

	private final JdbcClient jdbc;

	ChangeRequestRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	UUID insert(UUID requesterId, ChangeRequest.SubstitutionInput input, OffsetDateTime expiresAt) {
		return jdbc.sql("""
				insert into change_request (kind, status, requester_id, date, reason, expires_at, block_id, substitute_id)
				values ('SUBSTITUTION', 'PEER_PENDING', :requesterId, :date, :reason, :expiresAt, :blockId, :substituteId)
				returning id
				""")
			.param("requesterId", requesterId)
			.param("date", input.date())
			.param("reason", input.reason().strip())
			.param("expiresAt", expiresAt)
			.param("blockId", input.blockId())
			.param("substituteId", input.substituteId())
			.query(UUID.class)
			.single();
	}

	UUID insert(Makeup.Input input, UUID classId, OffsetDateTime expiresAt) {
		return jdbc.sql("""
				insert into change_request (kind, status, requester_id, date, reason, expires_at, period, length, class_id,
				                            subject_id, room_id)
				values ('MAKEUP', 'ADMIN_PENDING', :requesterId, :date, :reason, :expiresAt, :period, :length, :classId,
				        :subjectId, cast(:roomId as uuid))
				returning id
				""")
			.param("requesterId", input.teacherId())
			.param("date", input.date())
			.param("reason", input.reason().strip())
			.param("expiresAt", expiresAt)
			.param("period", input.period())
			.param("length", input.lastPeriod() - input.period() + 1)
			.param("classId", classId)
			.param("subjectId", input.subjectId())
			.param("roomId", input.roomId())
			.query(UUID.class)
			.single();
	}

	/** 승인할 때 만들 대강. */
	Substitution.Input substitution(UUID id) {
		return jdbc.sql("""
				select block_id, date, requester_id as teacher_id, substitute_id, reason from change_request where id = :id
				""").param("id", id).query(Substitution.Input.class).single();
	}

	/** 승인할 때 만들 보강. */
	Makeup.Input makeup(UUID id) {
		return jdbc.sql("""
				select r.date, r.period, r.length, c.grade, c.number, r.subject_id, r.requester_id as teacher_id, r.room_id,
				       r.reason
				from change_request r join school_class c on c.id = r.class_id where r.id = :id
				""").param("id", id).query(Makeup.Input.class).single();
	}

	/** 같은 수업의 대강을 신청하고 답을 기다리는지. */
	boolean isSubstitutionPending(UUID requesterId, UUID blockId, LocalDate date) {
		return exists("r.requester_id = :requesterId and r.block_id = :blockId and r.date = :date",
				Map.of("requesterId", requesterId, "blockId", blockId, "date", date));
	}

	/** 같은 시간의 보강을 신청하고 답을 기다리는지. */
	boolean isMakeupPending(Makeup.Input input) {
		return exists("""
				r.requester_id = :requesterId and r.kind = 'MAKEUP' and r.date = :date and r.period <= :last
				    and r.period + r.length > :first""", Map.of("requesterId", input.teacherId(), "date", input.date(),
				"first", input.period(), "last", input.lastPeriod()));
	}

	private boolean exists(String condition, Map<String, ?> params) {
		return jdbc
			.sql("select exists (select from change_request r where " + PENDING + " and r.expires_at > now() and " + condition
					+ ")")
			.params(params)
			.query(Boolean.class)
			.single();
	}

	void update(UUID id, Status status, String note) {
		jdbc.sql("update change_request set status = :status, note = :note where id = :id")
			.param("id", id)
			.param("status", status.name())
			.param("note", note)
			.update();
	}

	/** 승인해서 만든 대강이나 보강을 적는다. */
	void apply(UUID id, Kind kind, UUID appliedId) {
		String column = switch (kind) {
			case SUBSTITUTION -> "substitution_id";
			case MAKEUP -> "makeup_id";
		};
		jdbc.sql("update change_request set status = 'APPLIED', " + column + " = :appliedId where id = :id")
			.param("id", id)
			.param("appliedId", appliedId)
			.update();
	}

	/** 만들어질 때의 학기를 잠그기 위한 날짜. */
	Optional<LocalDate> dateOf(UUID id) {
		return jdbc.sql("select date from change_request where id = :id").param("id", id).query(LocalDate.class).optional();
	}

	Optional<ChangeRequest> find(UUID id) {
		return query("r.id = :id", Map.of("id", id)).stream().findFirst();
	}

	List<ChangeRequest> list(LocalDate from) {
		return query("coalesce(m.date, r.date) >= :from", Map.of("from", from));
	}

	List<ChangeRequest> listOf(UUID teacherId, LocalDate from) {
		return query("coalesce(m.date, r.date) >= :from and :teacherId in (r.requester_id, r.substitute_id)",
				Map.of("from", from, "teacherId", teacherId));
	}

	private List<ChangeRequest> query(String condition, Map<String, ?> params) {
		return jdbc.sql(REQUESTS + condition + ORDER).params(params).query(ChangeRequestRepository::request).list();
	}

	private static ChangeRequest request(ResultSet rs, int row) throws SQLException {
		UUID substitute = rs.getObject("substitute_id", UUID.class);
		return new ChangeRequest(rs.getObject("id", UUID.class), Kind.valueOf(rs.getString("kind")),
				Status.valueOf(rs.getString("status")),
				new Person(rs.getObject("requester_id", UUID.class), rs.getString("requester")),
				substitute == null ? null : new Person(substitute, rs.getString("substitute")),
				rs.getObject("date", LocalDate.class), rs.getInt("period"), rs.getInt("length"),
				List.of((String[]) rs.getArray("classes").getArray()), rs.getString("lesson"), rs.getString("room"),
				rs.getString("reason"), rs.getString("note"), rs.getObject("created_at", OffsetDateTime.class),
				rs.getObject("expires_at", OffsetDateTime.class));
	}

}
