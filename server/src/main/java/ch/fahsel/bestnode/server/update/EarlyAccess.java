package ch.fahsel.bestnode.server.update;

import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Early access (F28 §7, Peter's instance): every {@code bestnode.update.early-access-interval} the server lists its
 * releases, pre-releases included, takes the newest one newer than itself whose manifest verifies and that is neither
 * skipped nor undone, downloads and verifies it, and starts an update to it that is due at once: it happens as
 * soon as every running game is held (F53). Only with {@code bestnode.update.mode: early-access} and self-update on.
 */
@Component
class EarlyAccess implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(EarlyAccess.class);

	/** The first look after the start, so that the start is not slowed by it. */
	private static final Duration FIRST = Duration.ofMinutes(1);

	private final ReleaseProperties properties;

	private final SelfUpdate update;

	private final Releases releases;

	private final TournamentDirector director;

	private volatile Disposable running;

	EarlyAccess(ReleaseProperties properties, SelfUpdate update, Releases releases, TournamentDirector director) {
		this.properties = properties;
		this.update = update;
		this.releases = releases;
		this.director = director;
	}

	@Override
	public void start() {
		if (!properties.earlyAccess()) {
			return;
		}
		if (!update.enabled() || update.view().checking() != null) {
			LOG.warn("Early access is configured but the server does not update itself: {}",
					update.view().checking() != null ? update.view().checking() : update.view().selfUpdateNote());
			return;
		}
		LOG.info("Early access: the server installs every new release once the running games are held");
		running = Flux.interval(FIRST, properties.earlyAccessInterval())
			.onBackpressureDrop()
			.concatMap(tick -> look().onErrorResume(error -> {
				LOG.warn("Early access could not look for releases: {}", error.getMessage());
				return Mono.empty();
			}), 1)
			.subscribe(ignored -> {
			}, error -> LOG.error("Early access ended: {}", error.getMessage(), error));
	}

	@Override
	public void stop() {
		Disposable subscription = running;
		if (subscription != null) {
			subscription.dispose();
		}
		running = null;
	}

	@Override
	public boolean isRunning() {
		return running != null;
	}

	/** Looks for the newest release to take, and starts the update to it. */
	Mono<Void> look() {
		return update.readFolders()
			.then(releases.list())
			.flatMap(found -> newest(found.stream()
				.filter(release -> !update.leftOut(release.version()))
				.sorted(Comparator.comparing(Releases.Release::version, Versions::compare).reversed())
				.toList()))
			.flatMap(manifest -> update.prepared(manifest)
				.onErrorResume(ReleaseException.class, error -> {
					LOG.warn("Early access leaves BestNode server {} out: {}", manifest.version(), error.getMessage());
					return Mono.empty();
				}))
			.flatMap(manifest -> director.earlyAccess(manifest.version(), manifest.client(),
					manifest.minimumProtocol()))
			.then();
	}

	/** The first release whose manifest verifies and fits this Java, newest first; a release that does not is skipped. */
	private Mono<Manifest> newest(List<Releases.Release> candidates) {
		return Flux.fromIterable(candidates)
			.concatMap(release -> update.manifest(release.manifest())
				.filter(manifest -> manifest.version().equals(release.version())
						&& manifest.runtime() <= Runtime.version().feature())
				.map(Optional::of)
				.onErrorResume(error -> {
					LOG.warn("Early access skips release {}: {}", release.version(), error.getMessage());
					return Mono.just(Optional.empty());
				}), 1)
			.filter(Optional::isPresent)
			.map(Optional::get)
			.next();
	}
}
