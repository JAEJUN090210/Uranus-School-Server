package com.uranus.school.timetable;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 자동 편성 대기열. 서버가 여러 대여도 같은 편성을 두 번 실행하지 않는다. */
@Repository
class GenerationQueue {

	private final JdbcClient jdbc;

	GenerationQueue(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	record Job(UUID id, UUID schoolId, UUID termId, int minutes, Importance subjectSpread, Importance teacherBalance,
			Importance periodVariety) {

		Weights weights() {
			return new Weights(subjectSpread, teacherBalance, periodVariety);
		}

	}

	/** 플랫폼 범위에서 호출한다. 30초 동안 신호가 없는 편성은 서버가 멈춘 것으로 보고 다시 시작한다. */
	Optional<Job> claim(UUID worker) {
		return jdbc.sql("""
				update timetable
				set status = 'RUNNING', worker = :worker, heartbeat_at = now(), started_at = now(),
				    hard_penalty = null, soft_penalty = null
				where id = (
				    select id from timetable
				    where status = 'QUEUED' or (status = 'RUNNING' and heartbeat_at < now() - interval '30 seconds')
				    order by created_at limit 1 for update skip locked)
				returning id, school_id, term_id, minutes, subject_spread, teacher_balance, period_variety
				""").param("worker", worker).query(Job.class).optional();
	}

	/** 진행 상황을 저장하고, 계속해도 되면 true를 반환한다. 플랫폼 범위에서 호출한다. */
	boolean heartbeat(UUID id, UUID worker, Long hardPenalty, Long softPenalty) {
		return jdbc.sql("""
				update timetable set heartbeat_at = now(), hard_penalty = cast(:hard as bigint),
				                     soft_penalty = cast(:soft as bigint)
				where id = :id and worker = :worker and status = 'RUNNING'
				returning not stop_requested
				""")
			.param("id", id)
			.param("worker", worker)
			.param("hard", hardPenalty)
			.param("soft", softPenalty)
			.query(Boolean.class)
			.optional()
			.orElse(false);
	}

	/** 아직 이 작업자의 편성이면 상태를 바꾸고 true를 반환한다. 학교 범위에서 호출한다. */
	boolean finish(UUID id, UUID worker, Timetable.Status status) {
		return jdbc.sql("""
				update timetable set status = :status, worker = null, finished_at = now()
				where id = :id and worker = :worker and status = 'RUNNING'
				""").param("id", id).param("worker", worker).param("status", status.name()).update() == 1;
	}

	/** 서버를 끄기 전에 하던 편성을 대기열에 돌려놓는다. 플랫폼 범위에서 호출한다. */
	void requeue(UUID id, UUID worker) {
		jdbc.sql("""
				update timetable set status = 'QUEUED', worker = null, started_at = null
				where id = :id and worker = :worker and status = 'RUNNING'
				""").param("id", id).param("worker", worker).update();
	}

	/** 대기 중이면 취소하고, 계산 중이면 지금까지의 가장 좋은 결과로 끝내도록 요청한다. 학교 범위에서 호출한다. */
	void requestStop(UUID id) {
		jdbc.sql("""
				update timetable
				set stop_requested = true,
				    status = case when status = 'QUEUED' then 'CANCELLED' else status end,
				    finished_at = case when status = 'QUEUED' then now() end
				where id = :id and status in ('QUEUED', 'RUNNING')
				""").param("id", id).update();
	}

}
