package ch.fahsel.bestnode.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.jar.JarFile;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * The server's entry point for its self-update (F28, ADR 0047), the client's launcher (client ADR 1005) adapted: a
 * small program of its own, plain Java, not part of the server application and not under its rules. It starts the
 * server version the server chose under the app folder ({@code bestnode.update.folder}, or the environment variable
 * {@code BESTNODE_UPDATE_FOLDER}) if it is verified, fits this Java runtime and is not marked broken, else the newest
 * one that started before, else the server jar it was released with; each in a class loader of its own in this JVM:
 * no process is started. Without an app folder it starts the release's own server jar and nothing else.
 * <p>
 * Its main thread then waits for the running server to ask for a switch ({@link #switchVersion}) at an update, lets
 * it close itself, waits until the old version's threads have ended, and starts the version chosen then. A version
 * that throws while starting, that does not write {@value #STARTED} within the start timeout
 * ({@code bestnode.update.start-timeout}, 3 minutes), or that was tried before and never wrote it, is marked
 * {@value #BROKEN} and the previous one is started. Where a version cannot be replaced cleanly in this JVM (its
 * threads do not end, or it hangs while starting), the launcher ends the JVM with exit code {@value #RESTART} and the
 * platform's restart starts the next one.
 * <p>
 * The folder of a version {@code <app>/<version>/} holds {@value #JAR}, {@value #VERIFIED} (its SHA-256, written by
 * the server after it checked the download against the signed manifest), {@value #RUNTIME} (the Java feature version
 * it needs), and the markers {@value #TRIED}, {@value #STARTED} and {@value #BROKEN} (the reason). {@code <app>/}
 * {@value #CURRENT} names the version the server chose.
 */
public final class Launcher {

	public static final String JAR = "bestnode-server.jar";

	public static final String VERIFIED = "verified";

	public static final String RUNTIME = "runtime";

	public static final String TRIED = "tried";

	public static final String STARTED = "started";

	public static final String BROKEN = "broken";

	/** The file naming the version the server chose to run, {@value #BUNDLED} for the release's own jar. */
	public static final String CURRENT = "current";

	/** The system property with the version the launcher started; {@code bundled} for the release's own jar. */
	public static final String VERSION_PROPERTY = "bestnode.launcher.version";

	/** The system property with the app folder. */
	public static final String FOLDER_PROPERTY = "bestnode.launcher.folder";

	/** The system property with the version of the release's own jar, the one of an image or an installation (F31). */
	public static final String INSTALLED_PROPERTY = "bestnode.launcher.installed";

	/** The system property with the release's own server jar; by default {@value #JAR} beside the launcher. */
	public static final String BUNDLED_PROPERTY = "bestnode.launcher.bundled";

	public static final String BUNDLED = "bundled";

	/** The system property and environment variable with the app folder, as the server reads it. */
	static final String UPDATE_FOLDER = "bestnode.update.folder";

	static final String UPDATE_FOLDER_ENV = "BESTNODE_UPDATE_FOLDER";

	/** How long a new version has to write {@value #STARTED}. */
	static final String START_TIMEOUT = "bestnode.update.start-timeout";

	/** The exit code that asks the platform to start the JVM again (sysexits' EX_TEMPFAIL). */
	public static final int RESTART = 75;

	/** How long a closed version's threads may take to end before the JVM is restarted instead. */
	private static final Duration THREADS_END = Duration.ofSeconds(30);

	static final String UNPACKED = "unpacked";

	private static final String BOOT_CLASSES = "BOOT-INF/classes/";

	private static final String BUILD_INFO = "META-INF/build-info.properties";

	private static final Logger LOG = Logger.getLogger(Launcher.class.getName());

	private static final BlockingQueue<Runnable> SWITCHES = new LinkedBlockingQueue<>();

	private final Path folder;

	private final Path bundled;

	private final String bundledVersion;

	private final int runtime;

	private final Duration startTimeout;

	/** The threads that ran before the first version started: the launcher's own and the JVM's. */
	private final Set<Thread> own = new HashSet<>(Thread.getAllStackTraces().keySet());

	Launcher(Path folder, Path bundled, String bundledVersion, int runtime, Duration startTimeout) {
		this.folder = folder;
		this.bundled = bundled;
		this.bundledVersion = bundledVersion;
		this.runtime = runtime;
		this.startTimeout = startTimeout;
	}

	public static void main(String[] args) throws InterruptedException, IOException, URISyntaxException {
		Path bundled = bundledJar();
		String folder = System.getProperty(UPDATE_FOLDER, System.getenv(UPDATE_FOLDER_ENV));
		Duration timeout = Duration.parse("PT" + System.getProperty(START_TIMEOUT, "3m").toUpperCase(Locale.ROOT));
		var launcher = new Launcher(folder == null || folder.isBlank() ? null : Path.of(folder), bundled,
				versionOf(bundled).orElse("0"), Runtime.version().feature(), timeout);
		launcher.run(args);
	}

	/**
	 * Asks the launcher to switch to the version the server chose (F28 §4): called by the running server, through
	 * reflection from its own class loader, once it wrote {@value #CURRENT}. The launcher's main thread runs the given
	 * task, which closes the running server, and starts the chosen version.
	 *
	 * @param closeTheRunningVersion closes the running server's application context
	 */
	public static void switchVersion(Runnable closeTheRunningVersion) {
		SWITCHES.add(closeTheRunningVersion);
	}

	/** Starts the server, then each version it switches to; returns only when interrupted. */
	void run(String[] args) throws InterruptedException, IOException {
		URLClassLoader retired = null;
		while (true) {
			URLClassLoader loader = startNewest(args);
			Runnable close = SWITCHES.take();
			// a second request of a version that was switched away from already is dropped
			while (retired != null && close.getClass().getClassLoader() == retired) {
				close = SWITCHES.take();
			}
			try {
				close.run();
			}
			catch (RuntimeException ex) {
				LOG.log(Level.WARNING, "The running server did not close cleanly", ex);
			}
			if (!threadsEnded()) {
				LOG.warning(() -> "The closed server version left threads running after " + THREADS_END.toSeconds()
						+ " s; the JVM restarts with exit code " + RESTART + " to start the next version");
				System.exit(RESTART);
			}
			// the closed version's last threads may still be ending and load classes; its class loader is closed
			// at the next switch, the one before it now
			if (retired != null) {
				retired.close();
			}
			retired = loader;
		}
	}

	/**
	 * Starts the chosen version, else the newest one that started before, marking the ones that throw broken; the
	 * release's own jar last.
	 */
	URLClassLoader startNewest(String[] args) throws IOException {
		if (folder == null) {
			// no self-update: the release's own server, as java -jar would start it
			try {
				return start(bundled, BUNDLED, args);
			}
			catch (ReflectiveOperationException ex) {
				throw new IllegalStateException("the BestNode server " + bundled + " does not start", ex);
			}
		}
		List<Candidate> all = candidates();
		String chosen = chosen();
		List<Candidate> order = new ArrayList<>();
		all.stream().filter(each -> each.version().equals(chosen)).forEach(order::add);
		if (!BUNDLED.equals(chosen)) {
			all.stream()
				.filter(each -> !each.version().equals(chosen) && Files.exists(each.folder().resolve(STARTED)))
				.filter(each -> chosen == null || Versions.compare(each.version(), chosen) < 0)
				.forEach(order::add);
		}
		for (Candidate candidate : order) {
			Path tried = candidate.folder().resolve(TRIED);
			if (Files.exists(tried) && !Files.exists(candidate.folder().resolve(STARTED))) {
				mark(candidate, "it did not start the last time it was tried");
				continue;
			}
			Files.writeString(tried, "");
			Thread watchdog = watch(candidate);
			try {
				return start(candidate.jar(), candidate.version(), args);
			}
			catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError ex) {
				watchdog.interrupt();
				if (Files.exists(candidate.folder().resolve(STARTED))) {
					// it ran before: the cause is outside it (the database is down, the port is taken), so it stays
					// good and the platform starts the JVM again
					throw new IllegalStateException("BestNode server " + candidate.version()
							+ ", which ran before, does not start: " + cause(ex), ex);
				}
				LOG.log(Level.WARNING, "BestNode server " + candidate.version() + " did not start", ex);
				mark(candidate, "it did not start: " + cause(ex));
			}
		}
		removeOldUnpackings();
		try {
			return start(bundled, BUNDLED, args);
		}
		catch (ReflectiveOperationException ex) {
			throw new IllegalStateException("the BestNode server " + bundled + " does not start", ex);
		}
	}

	/**
	 * Watches a version's start: if it has not written {@value #STARTED} within the start timeout, it is marked broken
	 * and the JVM ends with {@value #RESTART}, so that the platform starts the previous version.
	 */
	private Thread watch(Candidate candidate) {
		return Thread.ofPlatform().daemon().name("bestnode-launcher-watch").start(() -> {
			try {
				Thread.sleep(startTimeout);
				if (!Files.exists(candidate.folder().resolve(STARTED))) {
					mark(candidate, "it did not start within " + startTimeout.toSeconds() + " s");
					LOG.warning(() -> "BestNode server " + candidate.version() + " did not start within "
							+ startTimeout.toSeconds() + " s; the JVM restarts with exit code " + RESTART);
					System.exit(RESTART);
				}
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			catch (IOException ex) {
				LOG.log(Level.WARNING, "The start of " + candidate.version() + " cannot be checked", ex);
			}
		});
	}

	/** Whether every non-daemon thread the closed version started has ended within {@link #THREADS_END}. */
	private boolean threadsEnded() throws InterruptedException {
		long deadline = System.nanoTime() + THREADS_END.toNanos();
		while (System.nanoTime() < deadline) {
			boolean left = Thread.getAllStackTraces()
				.keySet()
				.stream()
				.anyMatch(thread -> thread.isAlive() && !thread.isDaemon() && !own.contains(thread)
						&& thread != Thread.currentThread());
			if (!left) {
				return true;
			}
			Thread.sleep(200);
		}
		return false;
	}

	/** The version the server chose to run, {@code null} when it chose none. */
	private String chosen() throws IOException {
		Path file = folder.resolve(CURRENT);
		return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8).strip() : null;
	}

	/** Deletes the unpacked jars of earlier releases' own jars. */
	private void removeOldUnpackings() throws IOException {
		if (!Files.isDirectory(folder)) {
			return;
		}
		try (Stream<Path> children = Files.list(folder)) {
			for (Path child : children.filter(Files::isDirectory).toList()) {
				String name = child.getFileName().toString();
				if (name.startsWith("installed-") && !name.equals("installed-" + bundledVersion)) {
					deleteTree(child);
				}
			}
		}
	}

	/** The versions under the app folder that may run, newest first. */
	List<Candidate> candidates() throws IOException {
		if (!Files.isDirectory(folder)) {
			return List.of();
		}
		List<Candidate> found = new ArrayList<>();
		try (Stream<Path> children = Files.list(folder)) {
			for (Path child : children.filter(Files::isDirectory).toList()) {
				String version = child.getFileName().toString();
				// not older than the bundled jar, even when chosen: a newer installation (image) wins over the folder;
				// the server then reports the update to it as failed (F28)
				if (Versions.compare(version, bundledVersion) <= 0 || Files.exists(child.resolve(BROKEN))
						|| !verified(child) || needs(child) > runtime) {
					continue;
				}
				found.add(new Candidate(version, child, child.resolve(JAR)));
			}
		}
		found.sort(Comparator.comparing(Candidate::version, Versions::compare).reversed());
		return found;
	}

	private URLClassLoader start(Path jar, String version, String[] args) throws ReflectiveOperationException,
			IOException {
		String main;
		URL[] path;
		try (JarFile file = new JarFile(jar.toFile())) {
			var attributes = file.getManifest().getMainAttributes();
			String start = attributes.getValue("Start-Class");
			if (start != null && file.getEntry(BOOT_CLASSES) != null) {
				// a Spring Boot jar: run unpacked, since Boot's nested-jar URLs need its handlers on the system class
				// loader, which cannot see this class loader
				main = start;
				path = unpacked(jar, file, version);
			}
			else {
				main = attributes.getValue("Main-Class");
				path = new URL[] { jar.toUri().toURL() };
			}
		}
		if (main == null) {
			throw new IOException(jar + " names no Main-Class");
		}
		URLClassLoader loader = new URLClassLoader(path, ClassLoader.getPlatformClassLoader());
		System.setProperty(VERSION_PROPERTY, version);
		System.setProperty(INSTALLED_PROPERTY, bundledVersion);
		if (folder != null) {
			System.setProperty(FOLDER_PROPERTY, folder.toString());
		}
		Thread.currentThread().setContextClassLoader(loader);
		LOG.info(() -> "Starting BestNode server " + (BUNDLED.equals(version) ? bundledVersion : version) + " from "
				+ jar);
		try {
			Method entry = loader.loadClass(main).getMethod("main", String[].class);
			entry.invoke(null, (Object) args.clone());
			return loader;
		}
		catch (InvocationTargetException ex) {
			loader.close();
			if (ex.getCause() instanceof RuntimeException runtimeException) {
				throw runtimeException;
			}
			throw ex;
		}
		catch (ReflectiveOperationException | RuntimeException ex) {
			loader.close();
			throw ex;
		}
	}

	/**
	 * The class path of a Spring Boot jar, unpacked once into the app folder ({@code <version>/unpacked/}, for the
	 * release's own jar {@code installed-<its version>/unpacked/}, without an app folder in the temporary folder): its classes, then its libraries in the order of
	 * {@code classpath.idx}. A complete unpacking is marked with the jar's SHA-256.
	 */
	private URL[] unpacked(Path jar, JarFile file, String version) throws IOException {
		Path base = folder == null ? Path.of(System.getProperty("java.io.tmpdir"), "bestnode-server-" + bundledVersion)
				: BUNDLED.equals(version) ? folder.resolve("installed-" + bundledVersion) : folder.resolve(version);
		Path target = base.resolve(UNPACKED);
		Path complete = target.resolve(".complete");
		String sha256 = sha256(jar);
		if (!Files.isRegularFile(complete) || !Files.readString(complete, StandardCharsets.UTF_8).strip().equals(sha256)) {
			deleteTree(target);
			Files.createDirectories(target);
			Path root = target.toAbsolutePath().normalize();
			for (var entries = file.entries(); entries.hasMoreElements();) {
				var entry = entries.nextElement();
				// the build info (the server's version) sits beside BOOT-INF in the jar; unpacked it joins the classes
				String name = entry.getName().equals(BUILD_INFO) ? BOOT_CLASSES + BUILD_INFO : entry.getName();
				if (!name.startsWith("BOOT-INF/") || entry.isDirectory()) {
					continue;
				}
				Path out = root.resolve(name).normalize();
				if (!out.startsWith(root)) {
					throw new IOException(jar + " has an entry outside its folder: " + entry.getName());
				}
				Files.createDirectories(out.getParent());
				try (InputStream in = file.getInputStream(entry)) {
					Files.copy(in, out);
				}
			}
			Files.writeString(complete, sha256, StandardCharsets.UTF_8);
		}
		List<URL> urls = new ArrayList<>();
		urls.add(target.resolve(BOOT_CLASSES).toUri().toURL());
		Path index = target.resolve("BOOT-INF/classpath.idx");
		List<String> libraries = new ArrayList<>();
		if (Files.isRegularFile(index)) {
			for (String line : Files.readAllLines(index, StandardCharsets.UTF_8)) {
				String trimmed = line.strip();
				if (trimmed.startsWith("- ")) {
					libraries.add(trimmed.substring(2).replace("\"", ""));
				}
			}
		}
		else {
			try (Stream<Path> jars = Files.list(target.resolve("BOOT-INF/lib"))) {
				jars.map(each -> "BOOT-INF/lib/" + each.getFileName()).sorted().forEach(libraries::add);
			}
		}
		for (String library : libraries) {
			urls.add(target.resolve(library).toUri().toURL());
		}
		return urls.toArray(URL[]::new);
	}

	private static void deleteTree(Path path) throws IOException {
		if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(path)) {
			for (Path each : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(each);
			}
		}
	}

	/** Whether the jar's SHA-256 is the one the server wrote after checking the download. */
	private static boolean verified(Path version) throws IOException {
		Path jar = version.resolve(JAR);
		Path verified = version.resolve(VERIFIED);
		if (!Files.isRegularFile(jar) || !Files.isRegularFile(verified)) {
			return false;
		}
		return Files.readString(verified, StandardCharsets.UTF_8).strip().equalsIgnoreCase(sha256(jar));
	}

	private static int needs(Path version) throws IOException {
		Path file = version.resolve(RUNTIME);
		if (!Files.isRegularFile(file)) {
			return Integer.MAX_VALUE;
		}
		try {
			return Integer.parseInt(Files.readString(file, StandardCharsets.UTF_8).strip());
		}
		catch (NumberFormatException ex) {
			return Integer.MAX_VALUE;
		}
	}

	private static void mark(Candidate candidate, String reason) throws IOException {
		LOG.warning(() -> "BestNode server " + candidate.version() + " is marked broken: " + reason);
		Files.writeString(candidate.folder().resolve(BROKEN), reason + "\n", StandardCharsets.UTF_8);
	}

	private static String cause(Throwable error) {
		Throwable root = error;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
	}

	static String sha256(Path file) throws IOException {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[1 << 16];
			for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
				digest.update(buffer, 0, read);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("every Java has SHA-256", ex);
		}
	}

	/** The jar's {@code Implementation-Version}. */
	static Optional<String> versionOf(Path jar) throws IOException {
		if (!Files.isRegularFile(jar)) {
			return Optional.empty();
		}
		try (JarFile file = new JarFile(jar.toFile())) {
			return Optional.ofNullable(file.getManifest())
				.map(manifest -> manifest.getMainAttributes().getValue("Implementation-Version"));
		}
	}

	private static Path bundledJar() throws URISyntaxException {
		String set = System.getProperty(BUNDLED_PROPERTY);
		if (set != null) {
			return Path.of(set);
		}
		Path launcher = Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		return launcher.resolveSibling(JAR);
	}

	/** A version under the app folder. */
	record Candidate(String version, Path folder, Path jar) {
	}
}
