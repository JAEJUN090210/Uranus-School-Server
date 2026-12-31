package com.uranus.school.change;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.change.Swap.Side;
import com.uranus.school.change.Swap.Status;
import com.uranus.school.common.Person;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 수업 교체 요청. DatabaseScope의 학교 범위에서 호출해야 한다. */
@Repository
class SwapRepository {

	private static final String PENDING = "s.status in ('PEER_PENDING', 'ADMIN_PENDING')";

	private static final String SWAPS = """
			select s.id, case when %s and s.expires_at <= now() then 'EXPIRED' else s.status end as status,
			       s.reason, s.note, s.created_at, s.expires_at, %s, %s
			from swap s
			join timetable_block rb on rb.id = s.requester_block_id
			join timetable_block pb on pb.id = s.peer_block_id
			""".formatted(PENDING, side("requester", "rb"), side("peer", "pb"));

	private static final String ORDER = " order by s.created_at desc, s.id";

	private final JdbcClient jdbc;

	SwapRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static String side(String side, String block) {
		return """
				s.%1$s_id, (select t.name || coalesce('(' || t.label || ')', '') from teacher t where t.id = s.%1$s_id)
				    as %1$s_name,
				s.%1$s_block_id, s.%1$s_date, %2$s.period as %1$s_period, %2$s.length as %1$s_length,
				array(select c.grade || '-' || c.number
				      from timetable_lesson_class lc join school_class c on c.id = lc.class_id
				      where lc.lesson_id = %2$s.lesson_id order by c.grade, c.number) as %1$s_classes,
				(select string_agg(su.name, ', ' order by ts.position) from timetable_section ts
				 join subject su on su.id = ts.subject_id where ts.lesson_id = %2$s.lesson_id) as %1$s_lesson
				""".formatted(side, block);
	}

	Optional<UUID> teacherOf(UUID accountId) {
		return jdbc.sql("select id from teacher where account_id = :accountId")
			.param("accountId", accountId)
			.query(UUID.class)
			.optional();
	}

	/** 교체 요청에 답할 수 있는 교사. */
	Set<UUID> teachersWithAccount() {
		return new HashSet<>(
				jdbc.sql("select t.id from teacher t join account a on a.id = t.account_id where t.active and a.active")
					.query(UUID.class)
					.list());
	}

	record Label(String lesson, Person teacher) {
	}

	/** 학급 수업의 과목과 담당 교사. */
	Map<UUID, Label> labels(Collection<UUID> blockIds) {
		Map<UUID, Label> labels = new HashMap<>();
		if (!blockIds.isEmpty()) {
			jdbc.sql("""
					select b.id, su.name as lesson, t.id as teacher_id, t.name || coalesce('(' || t.label || ')', '') as teacher
					from timetable_block b
					join timetable_section s on s.lesson_id = b.lesson_id
					join subject su on su.id = s.subject_id
					join timetable_section_teacher st on st.section_id = s.id
					join teacher t on t.id = st.teacher_id
					where b.id in (:ids)
					""").param("ids", blockIds).query(rs -> {
				labels.put(rs.getObject("id", UUID.class), new Label(rs.getString("lesson"),
						new Person(rs.getObject("teacher_id", UUID.class), rs.getString("teacher"))));
			});
		}
		return labels;
	}

	record Occurrence(UUID blockId, LocalDate date) {
	}

	/** 답을 기다리는 요청에 들어 있는 수업. */
	Set<Occurrence> pending() {
		return new HashSet<>(jdbc.sql("""
				select s.requester_block_id as block_id, s.requester_date as date from swap s
				where %1$s and s.expires_at > now()
				union all
				select s.peer_block_id, s.peer_date from swap s where %1$s and s.expires_at > now()
				""".formatted(PENDING)).query(Occurrence.class).list());
	}

	UUID insert(UUID requesterId, UUID peerId, Swap.Input input, OffsetDateTime expiresAt) {
		return jdbc.sql("""
				insert into swap (requester_id, requester_block_id, requester_date, peer_id, peer_block_id, peer_date,
				                  reason, expires_at)
				values (:requesterId, :blockId, :date, :peerId, :peerBlockId, :peerDate, :reason, :expiresAt)
				returning id
				""")
			.param("requesterId", requesterId)
			.param("blockId", input.blockId())
			.param("date", input.date())
			.param("peerId", peerId)
			.param("peerBlockId", input.peerBlockId())
			.param("peerDate", input.peerDate())
			.param("reason", input.reason().strip())
			.param("expiresAt", expiresAt)
			.query(UUID.class)
			.single();
	}

	void update(UUID id, Status status, String note) {
		jdbc.sql("update swap set status = :status, note = :note where id = :id")
			.param("id", id)
			.param("status", status.name())
			.param("note", note)
			.update();
	}

	Optional<Swap> find(UUID id) {
		return jdbc.sql(SWAPS + "where s.id = :id").param("id", id).query(SwapRepository::swap).optional();
	}

	/** 두 수업 중 늦은 날이 from 이후인 요청. 최근에 요청한 것부터 보여준다. */
	List<Swap> list(LocalDate from) {
		return jdbc.sql(SWAPS + "where greatest(s.requester_date, s.peer_date) >= :from" + ORDER)
			.param("from", from)
			.query(SwapRepository::swap)
			.list();
	}

	/** 그 날 수업이 들어 있고 아직 되돌릴 수 있는 요청과 교체. */
	List<Swap> active(LocalDate date) {
		return jdbc.sql(SWAPS + """
				where :date in (s.requester_date, s.peer_date) and s.expires_at > now()
				  and s.status in ('PEER_PENDING', 'ADMIN_PENDING', 'APPLIED')
				""" + ORDER).param("date", date).query(SwapRepository::swap).list();
	}

	List<Swap> listOf(UUID teacherId, LocalDate from) {
		return jdbc.sql(SWAPS + """
				where greatest(s.requester_date, s.peer_date) >= :from and :teacherId in (s.requester_id, s.peer_id)
				""" + ORDER).param("from", from).param("teacherId", teacherId).query(SwapRepository::swap).list();
	}

	/**
	 * 그 날 적용되는 시간표에 없는 수업이 들어 있는, 아직 시작하지 않은 교체. 다른 시간표를 공개하면 생긴다.
	 * 한쪽 수업을 이미 했으면 지난 기록이 바뀌지 않도록 그대로 둔다.
	 */
	List<Swap> orphans(UUID termId) {
		return jdbc.sql(SWAPS + """
				join timetable_lesson rl on rl.id = rb.lesson_id
				join timetable_lesson pl on pl.id = pb.lesson_id
				join timetable t on t.id = rl.timetable_id
				where t.term_id = :termId and s.expires_at > now()
				  and s.status in ('PEER_PENDING', 'ADMIN_PENDING', 'APPLIED')
				  and (rl.timetable_id is distinct from applied_timetable(s.requester_date)
				       or pl.timetable_id is distinct from applied_timetable(s.peer_date))
				""" + ORDER).param("termId", termId).query(SwapRepository::swap).list();
	}

	private static Swap swap(ResultSet rs, int row) throws SQLException {
		return new Swap(rs.getObject("id", UUID.class), Status.valueOf(rs.getString("status")), side(rs, "requester"),
				side(rs, "peer"), rs.getString("reason"), rs.getString("note"),
				rs.getObject("created_at", OffsetDateTime.class), rs.getObject("expires_at", OffsetDateTime.class));
	}

	private static Side side(ResultSet rs, String side) throws SQLException {
		return new Side(new Person(rs.getObject(side + "_id", UUID.class), rs.getString(side + "_name")),
				rs.getObject(side + "_block_id", UUID.class), rs.getObject(side + "_date", LocalDate.class),
				rs.getInt(side + "_period"), rs.getInt(side + "_length"),
				List.of((String[]) rs.getArray(side + "_classes").getArray()), rs.getString(side + "_lesson"));
	}

}
