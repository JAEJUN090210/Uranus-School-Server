package com.uranus.school.push;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.uranus.school.database.DatabaseScope;
import com.uranus.school.push.FirebaseClient.Result;
import com.uranus.school.push.FirebaseClient.Status;
import com.uranus.school.push.PushQueue.Job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** 대기열의 소식을 받을 기기마다 보낸다. 보내는 동안 다음 소식이 기다리지 않도록 소식마다 따로 실행한다. */
@Component
@EnableConfigurationProperties(PushSender.Settings.class)
class PushSender implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(PushSender.class);

	private static final int ATTEMPTS = 4;

	/**
	 * @param concurrency 동시에 보낼 개수
	 * @param retryDelay 처음 다시 보내기 전에 기다릴 시간. 다시 보낼 때마다 두 배로 늘린다.
	 */
	@ConfigurationProperties("uranus.push")
	record Settings(Duration pollInterval, int concurrency, Duration retryDelay) {
	}

	private record Push(String address, PushText text) {
	}

	private final DatabaseScope scope;

	private final PushQueue queue;

	private final PushDeviceRepository devices;

	private final FirebaseClient firebase;

	private final Settings settings;

	private final Semaphore sending;

	private volatile CountDownLatch stopped = new CountDownLatch(0);

	private Thread poller;

	private ExecutorService executor;

	PushSender(DatabaseScope scope, PushQueue queue, PushDeviceRepository devices, FirebaseClient firebase,
			Settings settings) {
		this.scope = scope;
		this.queue = queue;
		this.devices = devices;
		this.firebase = firebase;
		this.settings = settings;
		this.sending = new Semaphore(settings.concurrency());
	}

	@Override
	public void start() {
		if (!firebase.configured()) {
			log.info("URANUS_FIREBASE_KEY가 없어 푸시 알림을 보내지 않습니다.");
			return;
		}
		stopped = new CountDownLatch(1);
		executor = Executors.newVirtualThreadPerTaskExecutor();
		poller = Thread.ofPlatform().name("push").start(this::poll);
	}

	@Override
	public void stop() {
		if (!isRunning()) {
			return;
		}
		stopped.countDown();
		try {
			poller.join(Duration.ofSeconds(10));
			executor.shutdown();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return stopped.getCount() > 0;
	}

	private void poll() {
		while (isRunning()) {
			try {
				var job = scope.platform(queue::claim);
				if (job.isPresent()) {
					if (!job.get().late()) {
						executor.execute(() -> deliver(job.get()));
					}
					continue;
				}
			}
			catch (RuntimeException ex) {
				log.error("푸시 대기열을 처리하지 못했습니다.", ex);
			}
			pause(settings.pollInterval());
		}
	}

	private void deliver(Job job) {
		try {
			List<Push> waiting = scope.school(job.schoolId(), () -> pushes(job));
			int failed = 0;
			Duration delay = settings.retryDelay();
			for (int attempt = 1; !waiting.isEmpty(); attempt++) {
				List<Result> results = sendAll(waiting);
				List<String> gone = new ArrayList<>();
				List<Push> again = new ArrayList<>();
				Duration wait = delay;
				for (int i = 0; i < results.size(); i++) {
					Result result = results.get(i);
					switch (result.status()) {
						case SENT -> {
						}
						case GONE -> gone.add(waiting.get(i).address());
						case FAILED -> failed++;
						case RETRY -> {
							again.add(waiting.get(i));
							wait = result.atLeast().compareTo(wait) > 0 ? result.atLeast() : wait;
						}
					}
				}
				if (!gone.isEmpty()) {
					scope.school(job.schoolId(), () -> {
						devices.delete(gone);
						return null;
					});
				}
				if (!again.isEmpty() && (attempt == ATTEMPTS || pause(wait))) {
					failed += again.size();
					break;
				}
				waiting = again;
				delay = delay.multipliedBy(2);
			}
			if (failed > 0) {
				log.warn("소식 {}을 기기 {}대에 보내지 못했습니다.", job.newsId(), failed);
			}
		}
		catch (RuntimeException ex) {
			log.error("소식 {}을 푸시로 보내지 못했습니다.", job.newsId(), ex);
		}
	}

	private List<Push> pushes(Job job) {
		return queue.find(job.newsId())
			.map(news -> devices.findRecipients(news.id())
				.stream()
				.map(to -> new Push(to.address(), PushText.of(news, to.student(), to.teacherId())))
				.toList())
			.orElse(List.of());
	}

	private List<Result> sendAll(List<Push> pushes) {
		List<Callable<Result>> tasks = pushes.stream().<Callable<Result>>map(push -> () -> send(push)).toList();
		try (ExecutorService batch = Executors.newVirtualThreadPerTaskExecutor()) {
			return batch.invokeAll(tasks).stream().map(Future::resultNow).toList();
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private Result send(Push push) throws InterruptedException {
		sending.acquire();
		try {
			return firebase.send(push.address(), push.text());
		}
		catch (RuntimeException ex) {
			log.error("푸시를 보내지 못했습니다.", ex);
			return Result.of(Status.FAILED);
		}
		finally {
			sending.release();
		}
	}

	/** 기다리는 동안 서버를 끄면 true를 반환한다. */
	private boolean pause(Duration duration) {
		try {
			return stopped.await(duration.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
