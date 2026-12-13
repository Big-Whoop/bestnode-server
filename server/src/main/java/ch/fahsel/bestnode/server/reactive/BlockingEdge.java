package ch.fahsel.bestnode.server.reactive;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

/**
 * The server's two hand-offs (F05, ADR 0023): password hashing, which is slow on purpose, runs on a bounded scheduler
 * with as many threads as cores, so that a flood of sign-ins queues instead of eating memory; and sending mail,
 * which {@code JavaMailSender} does only as blocking calls, runs on virtual threads.
 */
@SchedulerWrapper
@Component
public class BlockingEdge implements DisposableBean {

	/** Hashes waiting beyond this many are refused rather than queued. */
	private static final int MAX_QUEUED_HASHES = 10_000;

	private final Scheduler hashing = Schedulers.newBoundedElastic(Runtime.getRuntime().availableProcessors(),
			MAX_QUEUED_HASHES, "password-hashing");

	private final ExecutorService virtualThreads = Executors.newVirtualThreadPerTaskExecutor();

	private final Scheduler blocking = Schedulers.fromExecutorService(virtualThreads, "blocking-io");

	/** The scheduler for password hashing, also for Spring Security's authentication manager. */
	public Scheduler hashing() {
		return hashing;
	}

	/** Computes a password hash, or checks one, off the event loop. */
	public <T> Mono<T> hash(Callable<T> work) {
		return Mono.fromCallable(work).subscribeOn(hashing);
	}

	/** Runs a call that blocks, such as sending a mail, on a virtual thread. */
	public <T> Mono<T> blocking(Callable<T> work) {
		return Mono.fromCallable(work).subscribeOn(blocking);
	}

	@Override
	public void destroy() {
		hashing.dispose();
		blocking.dispose();
		virtualThreads.shutdown();
	}
}
