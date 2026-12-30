package com.uranus.school.timetable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import com.uranus.school.database.DatabaseScope;
import com.uranus.school.masterdata.Slot;
import com.uranus.school.timetable.GenerationQueue.Job;
import com.uranus.school.timetable.solver.PlanSolver;
import com.uranus.school.timetable.solver.PlanSolver.Progress;

/**
 * 대기열의 자동 편성을 정해진 개수만큼 동시에 실행한다.
 * 스레드에 인터럽트를 걸면 사용 중인 DB 연결이 끊길 수 있으므로, 멈출 때는 CountDownLatch로 알린다.
 */
@Component
@EnableConfigurationProperties(GenerationWorker.Settings.class)
class GenerationWorker implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(GenerationWorker.class);

	/**
	 * @param workers 서버 한 대에서 동시에 편성할 개수
	 * @param unimproved 필수 조건을 모두 지킨 뒤 이만큼 나아지지 않으면 일찍 끝낸다.
	 */
	@ConfigurationProperties("uranus.generation")
	record Settings(int workers, Duration pollInterval, Duration unimproved) {
	}

	private final DatabaseScope scope;

	private final GenerationQueue queue;

	private final TimetableRepository timetables;

	private final ConditionsLoader conditions;

	private final Settings settings;

	private final List<Thread> threads = new ArrayList<>();

	private volatile CountDownLatch stopped = new CountDownLatch(0);

	GenerationWorker(DatabaseScope scope, GenerationQueue queue, TimetableRepository timetables,
			ConditionsLoader conditions, Settings settings) {
		this.scope = scope;
		this.queue = queue;
		this.timetables = timetables;
		this.conditions = conditions;
		this.settings = settings;
	}

	@Override
	public void start() {
		stopped = new CountDownLatch(1);
		for (int i = 1; i <= settings.workers(); i++) {
			threads.add(Thread.ofPlatform().name("generation-" + i).start(this::work));
		}
	}

	@Override
	public void stop() {
		stopped.countDown();
		for (Thread thread : threads) {
			try {
				thread.join(Duration.ofSeconds(10));
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return;
			}
		}
		threads.clear();
	}

	@Override
	public boolean isRunning() {
		return stopped.getCount() > 0;
	}

	private void work() {
		while (isRunning()) {
			try {
				UUID worker = UUID.randomUUID();
				var job = scope.platform(() -> queue.claim(worker));
				if (job.isPresent()) {
					run(job.get(), worker);
					continue;
				}
			}
			catch (RuntimeException ex) {
				log.error("자동 편성 대기열을 처리하지 못했습니다.", ex);
			}
			pause();
		}
	}

	private void run(Job job, UUID worker) {
		try {
			record Problem(List<Unit> units, Conditions conditions) {
			}
			Problem problem = scope.school(job.schoolId(), () -> new Problem(timetables.content(job.id()).units(),
					conditions.load(job.schoolId(), job.termId())));
			AtomicReference<Progress> progress = new AtomicReference<>();
			PlanSolver solver = new PlanSolver(problem.units(), problem.conditions(), job.weights(),
					Duration.ofMinutes(job.minutes()), settings.unimproved(), progress::set);
			CountDownLatch solved = new CountDownLatch(1);
			Thread monitor = Thread.ofVirtual().start(() -> monitor(job, worker, solver, progress, solved));
			Map<UUID, Slot> starts;
			try {
				starts = solver.solve();
			}
			finally {
				solved.countDown();
				join(monitor);
			}
			if (!isRunning()) {
				requeue(job, worker);
				return;
			}
			Progress result = progress.get();
			scope.platform(() -> queue.heartbeat(job.id(), worker, result == null ? 0 : result.hardPenalty(),
					result == null ? 0 : result.softPenalty()));
			scope.school(job.schoolId(), () -> {
				if (queue.finish(job.id(), worker, Timetable.Status.DONE)) {
					timetables.placeBlocks(starts);
				}
				return null;
			});
		}
		catch (RuntimeException ex) {
			if (!isRunning()) {
				requeue(job, worker);
				return;
			}
			log.error("시간표 {} 자동 편성에 실패했습니다.", job.id(), ex);
			scope.school(job.schoolId(), () -> queue.finish(job.id(), worker, Timetable.Status.FAILED));
		}
	}

	/** 1초마다 진행 상황을 저장하고 중지 요청을 확인한다. */
	private void monitor(Job job, UUID worker, PlanSolver solver, AtomicReference<Progress> progress,
			CountDownLatch solved) {
		do {
			try {
				Progress current = progress.get();
				boolean proceed = scope.platform(() -> queue.heartbeat(job.id(), worker,
						current == null ? null : current.hardPenalty(), current == null ? null : current.softPenalty()));
				if (!proceed || !isRunning()) {
					solver.stop();
				}
			}
			catch (RuntimeException ex) {
				log.warn("시간표 {}의 진행 상황을 저장하지 못했습니다.", job.id(), ex);
			}
		}
		while (!await(solved, Duration.ofSeconds(1)));
	}

	private void requeue(Job job, UUID worker) {
		scope.platform(() -> {
			queue.requeue(job.id(), worker);
			return null;
		});
	}

	private static void join(Thread thread) {
		try {
			thread.join();
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private void pause() {
		await(stopped, settings.pollInterval());
	}

	private static boolean await(CountDownLatch latch, Duration timeout) {
		try {
			return latch.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
