package ch.fahsel.bestnode.server.update;

import ch.fahsel.bestnode.server.ApplicationExit;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import ch.fahsel.bestnode.server.tournament.UpdateInstaller;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * The server's self-update (F28, ADR 0047). It checks the latest release's signed manifest at start and every
 * {@code bestnode.update.interval}; with self-update on (started by its launcher, with an app folder) it downloads and
 * verifies the version an admin schedules an update to (F27), and at the update writes that version as the one to run
 * and hands over to the launcher, which starts it in this JVM. Without self-update the server stops at the update
 * (exit code 0) and its operator replaces it.
 * <p>
 * A version started by the launcher writes {@code started} into its folder once it runs (this Lifecycle starts last),
 * and older versions than the one before it are deleted. The launcher marks a version {@code broken} that does not get
 * there; the version it falls back to reports the update as failed (F27 step 7).
 */
@Component
public class SelfUpdate implements UpdateInstaller, SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(SelfUpdate.class);

	/** The files of the launcher (its {@code Launcher} constants): a version's jar, markers, and the chosen version. */
	static final String JAR = "bestnode-server.jar";

	static final String VERIFIED = "verified";

	static final String RUNTIME = "runtime";

	static final String STARTED = "started";

	static final String BROKEN = "broken";

	static final String CURRENT = "current";

	static final String PARTIAL = ".partial";

	/** The versions early access leaves out (Skip this version), one per line. */
	static final String SKIPPED = "skipped";

	private final ReleaseProperties properties;

	private final Releases releases;

	private final LauncherBridge launcher;

	private final BlockingEdge edge;

	private final ApplicationExit exit;

	private final ConfigurableApplicationContext context;

	private final String version;

	private final Path folder;

	private final List<PublicKey> keys;

	private final Clock clock = Clock.systemUTC();

	private final AtomicReference<ReleaseView> view;

	private final Sinks.Many<Boolean> checks = Sinks.many().multicast().onBackpressureBuffer(16, false);

	/** Completes once this version has proven its start (F53). */
	private final Sinks.Empty<Void> proven = Sinks.empty();

	private volatile Disposable running;

	public SelfUpdate(ReleaseProperties properties, Releases releases, LauncherBridge launcher, BlockingEdge edge,
			ApplicationExit exit, ConfigurableApplicationContext context, Optional<BuildProperties> build) {
		this.properties = properties;
		this.releases = releases;
		this.launcher = launcher;
		this.edge = edge;
		this.exit = exit;
		this.context = context;
		this.version = build.map(BuildProperties::getVersion).orElse("0.0.0");
		this.folder = launcher.folder().orElse(properties.folder());
		this.keys = properties.publicKey() == null || properties.publicKey().isBlank() ? List.of()
				: Manifest.keys(properties.publicKey());
		boolean on = launcher.present() && folder != null;
		// F31: a self-update on the volume runs instead of the image's own, older server; say so
		String installed = launcher.installedVersion().filter(other -> !other.equals(version)).orElse(null);
		String note = on && launcher.startedVersion().isPresent() && installed != null
				? "folder " + folder + "; running " + version + " from it, the installation (its image) has " + installed
				: on ? "folder " + folder
				: folder == null ? "no bestnode.update.folder: the operator replaces the server"
						: "not started by its launcher: the operator replaces the server";
		String checking = !properties.check() ? "checking for releases is switched off"
				: keys.isEmpty() ? "no update key is configured" : null;
		this.view = new AtomicReference<>(new ReleaseView(version, on, note, properties.mode(), checking, null, null,
				null, null, List.of(), null, List.of(), null));
	}

	/** Where the server's version and releases stand. */
	public ReleaseView view() {
		return view.get();
	}

	/** Whether the server updates itself. */
	public boolean enabled() {
		return view.get().selfUpdate();
	}

	@Override
	public boolean runs(String serverVersion) {
		return Versions.compare(version, serverVersion) >= 0;
	}

	/** The running version. */
	String version() {
		return version;
	}

	/** Checks for a new release now. */
	public void checkNow() {
		if (view.get().checking() != null) {
			throw new ReleaseException(view.get().checking());
		}
		synchronized (checks) {
			checks.tryEmitNext(true);
		}
	}

	@Override
	public Mono<Needs> prepare(String target) {
		if (!enabled()) {
			return Mono.just(Needs.UNKNOWN);
		}
		if (!Versions.valid(target)) {
			return Mono.error(new UpdateRefusedException(target + " is no version"));
		}
		if (keys.isEmpty()) {
			return Mono.error(new UpdateRefusedException("no update key is configured"));
		}
		return manifest(manifestUrl(target))
			.flatMap(manifest -> {
				if (!manifest.version().equals(target)) {
					return Mono.error(new ReleaseException("the manifest is for " + manifest.version() + ", not " + target));
				}
				return prepared(manifest);
			})
			.map(manifest -> new Needs(manifest.client(), manifest.minimumProtocol()))
			.onErrorMap(ReleaseException.class, error -> new UpdateRefusedException(error.getMessage(), error));
	}

	/**
	 * The release's jar downloaded and verified in its version folder, unless it is there already; refused when it
	 * needs a newer Java or the launcher undid it before.
	 */
	Mono<Manifest> prepared(Manifest manifest) {
		if (manifest.runtime() > Runtime.version().feature()) {
			return Mono.error(new ReleaseException(manifest.version() + " needs Java " + manifest.runtime()
					+ ": replace the server's image or runtime"));
		}
		Path at = folder.resolve(manifest.version());
		return edge.blocking(() -> {
			if (Files.exists(at.resolve(BROKEN))) {
				throw new ReleaseException(manifest.version() + " was undone: "
						+ Files.readString(at.resolve(BROKEN), StandardCharsets.UTF_8).strip());
			}
			return verified(at, manifest.jar().sha256());
		}).flatMap(done -> {
			if (done) {
				return Mono.just(manifest);
			}
			change(current -> current.preparing(manifest.version()));
			Path partial = folder.resolve(PARTIAL)
				.resolve(manifest.version() + "-" + UUID.randomUUID() + ".jar");
			return releases.download(manifest.jar(), partial)
				.flatMap(file -> edge.blocking(() -> {
					Files.createDirectories(at);
					Files.move(file, at.resolve(JAR), StandardCopyOption.REPLACE_EXISTING);
					Files.writeString(at.resolve(RUNTIME), Integer.toString(manifest.runtime()));
					Files.writeString(at.resolve(VERIFIED), manifest.jar().sha256());
					return manifest;
				}))
				.doOnSuccess(ready -> LOG.info("BestNode server {} is downloaded and verified", manifest.version()))
				.doOnError(error -> change(current -> current.failed(error.getMessage())))
				.doFinally(signal -> change(current -> current.preparing(null)))
				.flatMap(ready -> readFolders().thenReturn(ready));
		});
	}

	@Override
	public Mono<Void> proven() {
		return proven.asMono();
	}

	@Override
	public Mono<Optional<String>> undone(String target) {
		if (!Versions.valid(target)) {
			return Mono.just(Optional.empty());
		}
		Optional<String> other = target.equals(version) || !Versions.valid(version) ? Optional.empty()
				: Optional.of("the server still runs " + version + " instead of " + target);
		if (folder == null) {
			return Mono.just(other);
		}
		Path broken = folder.resolve(target).resolve(BROKEN);
		// the launcher writes "it did not start: ..."; the notice says "The update failed and was undone: 0.11.0 did
		// not start: ..."; without that, the update failed if another version than its target runs now
		return edge.blocking(() -> Files.exists(broken)
				? Optional.of(target + " " + Files.readString(broken, StandardCharsets.UTF_8).strip().replaceFirst("^it ", ""))
				: other);
	}

	@Override
	public void stopFor(String target) {
		if (enabled() && target != null && Versions.valid(target)) {
			Path at = folder.resolve(target);
			try {
				String sha256 = Files.isRegularFile(at.resolve(VERIFIED))
						? Files.readString(at.resolve(VERIFIED), StandardCharsets.UTF_8).strip() : "";
				if (verified(at, sha256)) {
					// written aside and moved, so that the launcher never reads half a version
					Path written = Files.writeString(folder.resolve(CURRENT + PARTIAL), target);
					Files.move(written, folder.resolve(CURRENT), StandardCopyOption.REPLACE_EXISTING,
							StandardCopyOption.ATOMIC_MOVE);
					LOG.info("Switching from BestNode server {} to {}", version, target);
					launcher.switchVersion(context::close);
					return;
				}
				LOG.warn("BestNode server {} is not downloaded and verified; the server stops instead", target);
			}
			catch (IOException | ReleaseException ex) {
				LOG.warn("BestNode server {} cannot be installed ({}); the server stops instead", target,
						ex.getMessage());
			}
		}
		exit.exit(0);
	}

	@Override
	public Mono<Void> skip(String target) {
		if (folder == null) {
			return Mono.empty();
		}
		return edge.blocking(() -> {
			Files.createDirectories(folder);
			Files.writeString(folder.resolve(SKIPPED), target + "\n", StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			LOG.info("Early access leaves BestNode server {} out", target);
			return target;
		}).then(readFolders());
	}

	@Override
	public void start() {
		// a start that cannot be noted is no proof: the launcher undoes the version, and games held for it stay held (F53)
		Mono<Void> confirmed = (enabled() ? confirmStart() : Mono.<Void>empty()).doOnSuccess(done -> proven.tryEmitEmpty())
			.onErrorResume(error -> {
				LOG.error("The start of this version cannot be noted: {}", error.getMessage());
				return Mono.empty();
			});
		Flux<Void> checking = view.get().checking() != null ? Flux.empty()
				: Flux.merge(Flux.interval(Duration.ZERO, properties.interval()).map(tick -> false), checks.asFlux())
					.onBackpressureLatest()
					.concatMap(ignored -> check().onErrorResume(error -> {
						LOG.warn("Checking for a new BestNode server failed: {}", error.getMessage());
						change(current -> current.failed(error.getMessage()));
						return Mono.empty();
					}), 1);
		running = confirmed.then(readFolders().onErrorResume(error -> Mono.empty()))
			.thenMany(checking)
			.subscribe(ignored -> {
			}, error -> LOG.error("Self-update ended: {}", error.getMessage(), error));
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

	@Override
	public int getPhase() {
		// last: started means the database is migrated, the web server listens and every Lifecycle started
		return Integer.MAX_VALUE;
	}

	/** The newest release, by the latest release's manifest. */
	private Mono<Void> check() {
		return manifest(properties.url()).doOnNext(manifest -> {
			boolean newer = Versions.compare(manifest.version(), version) > 0;
			if (newer) {
				LOG.info("BestNode server {} is available (this is {})", manifest.version(), version);
			}
			change(current -> current.checked(clock.instant(), newer ? manifest.version() : null,
					newer ? manifest.notes() : null));
		}).then();
	}

	/** A release's manifest, fetched and verified. */
	Mono<Manifest> manifest(URI url) {
		return releases.fetch(url, Manifest.MAX_BYTES).map(bytes -> Manifest.verified(bytes, keys));
	}

	/**
	 * The manifest of a version: the latest release's URL with {@code latest/download} turned into that version's
	 * tag; another URL (a test's or an operator's mirror) as it is, its version checked by the caller.
	 */
	URI manifestUrl(String target) {
		String url = properties.url().toString();
		return URI.create(url.replace("/releases/latest/download/", "/releases/download/v" + target + "/"));
	}

	/** Writes {@code started} for the version the launcher started, and deletes versions older than the one before. */
	private Mono<Void> confirmStart() {
		Optional<String> started = launcher.startedVersion();
		if (started.isEmpty()) {
			return Mono.empty();
		}
		return edge.blocking(() -> {
			Path at = folder.resolve(started.get());
			if (!Files.exists(at.resolve(STARTED))) {
				Files.writeString(at.resolve(STARTED), clock.instant().toString());
				LOG.info("BestNode server {} started", started.get());
			}
			return true;
		}).then(edge.blocking(() -> {
			cleanUp(started.get());
			return true;
		}).then().onErrorResume(error -> {
			LOG.warn("Older versions could not be deleted: {}", error.getMessage());
			return Mono.empty();
		}));
	}

	/** Deletes every version folder below the running one except the newest that started before it. */
	private void cleanUp(String current) throws IOException {
		List<String> older = versionFolders().stream()
			.filter(each -> Versions.compare(each, current) < 0)
			.sorted(Comparator.comparing((String each) -> each, Versions::compare).reversed())
			.toList();
		String keep = older.stream().filter(each -> Files.exists(folder.resolve(each).resolve(STARTED))).findFirst()
			.orElse(null);
		for (String each : older) {
			if (!each.equals(keep)) {
				deleteTree(folder.resolve(each));
			}
		}
	}

	/** What the app folder holds: verified versions, skipped ones, and the newest one that was undone. */
	Mono<Void> readFolders() {
		if (folder == null) {
			return Mono.empty();
		}
		return edge.blocking(() -> {
			List<String> verified = new ArrayList<>();
			ReleaseView.Broken broken = null;
			for (String each : versionFolders().stream()
				.sorted(Comparator.comparing((String name) -> name, Versions::compare).reversed())
				.toList()) {
				Path at = folder.resolve(each);
				if (Files.exists(at.resolve(BROKEN))) {
					if (broken == null && Versions.compare(each, version) > 0) {
						broken = new ReleaseView.Broken(each,
								Files.readString(at.resolve(BROKEN), StandardCharsets.UTF_8).strip());
					}
				}
				else if (Files.isRegularFile(at.resolve(VERIFIED))) {
					verified.add(each);
				}
			}
			Path skippedFile = folder.resolve(SKIPPED);
			List<String> skipped = Files.isRegularFile(skippedFile)
					? Files.readAllLines(skippedFile, StandardCharsets.UTF_8).stream().map(String::strip)
						.filter(line -> !line.isEmpty()).distinct().toList()
					: List.of();
			ReleaseView.Broken undone = broken;
			change(current -> current.folders(List.copyOf(verified), skipped, undone));
			return true;
		}).then();
	}

	/** Whether a version is to be left out by early access: skipped by an admin, or undone by the launcher. */
	boolean leftOut(String candidate) {
		ReleaseView current = view.get();
		return current.skipped().contains(candidate)
				|| current.broken() != null && current.broken().version().equals(candidate)
				|| Versions.compare(candidate, version) <= 0;
	}

	private List<String> versionFolders() throws IOException {
		if (!Files.isDirectory(folder)) {
			return List.of();
		}
		try (Stream<Path> children = Files.list(folder)) {
			return children.filter(Files::isDirectory)
				.map(child -> child.getFileName().toString())
				.filter(Versions::valid)
				.toList();
		}
	}

	private static boolean verified(Path at, String sha256) throws IOException {
		Path jar = at.resolve(JAR);
		Path verified = at.resolve(VERIFIED);
		if (sha256 == null || sha256.isEmpty() || !Files.isRegularFile(jar) || !Files.isRegularFile(verified)) {
			return false;
		}
		return Files.readString(verified, StandardCharsets.UTF_8).strip().equals(sha256) && sha256(jar).equals(sha256);
	}

	private static String sha256(Path file) throws IOException {
		try (var in = Files.newInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[1 << 16];
			for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
				digest.update(buffer, 0, read);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("this Java has no SHA-256", ex);
		}
	}

	private static void deleteTree(Path path) throws IOException {
		if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(path)) {
			for (Path each : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(each);
			}
		}
	}

	private ReleaseView change(UnaryOperator<ReleaseView> change) {
		return view.updateAndGet(change);
	}
}
