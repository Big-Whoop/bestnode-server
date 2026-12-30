package ch.fahsel.bestnode.server.update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import ch.fahsel.bestnode.server.support.RecordedExit;
import ch.fahsel.bestnode.server.tournament.UpdateInstaller;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.support.StaticApplicationContext;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

/**
 * The server's self-update (F28 §4, §5, §7): a version is downloaded and verified before an update to it can be
 * scheduled, refused with a wrong checksum, a newer Java or after it was undone; at the update the server names it and
 * hands over to the launcher, or stops without self-update; a skipped or undone version is left out.
 */
class SelfUpdateTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	private static final AtomicReference<byte[]> MANIFEST = new AtomicReference<>(new byte[0]);

	private static final byte[] JAR = "a new server".getBytes(StandardCharsets.UTF_8);

	private static final DisposableServer SERVER = HttpServer.create()
		.host("127.0.0.1")
		.port(0)
		.route(routes -> routes.get("/update.json", (request, response) -> response.sendByteArray(Mono.just(MANIFEST.get())))
			.get("/server.jar", (request, response) -> response.sendByteArray(Mono.just(JAR))))
		.bindNow();

	private static final BlockingEdge EDGE = new BlockingEdge();

	@TempDir
	Path app;

	private final RecordedExit exit = new RecordedExit();

	private final List<Runnable> switches = new ArrayList<>();

	private SelfUpdate update;

	@AfterAll
	static void close() {
		SERVER.disposeNow();
		EDGE.destroy();
	}

	@BeforeEach
	void selfUpdate() {
		var properties = new ReleaseProperties(true, URI.create("http://127.0.0.1:" + SERVER.port() + "/update.json"),
				URI.create("http://127.0.0.1:" + SERVER.port() + "/releases"), TestKeys.publicPem(TestKeys.KEY),
				List.of("127.0.0.1"), app, Duration.ofHours(24), Duration.ofMinutes(15), "early-access",
				Duration.ofSeconds(30));
		var launcher = new LauncherBridge() {

			@Override
			boolean present() {
				return true;
			}

			@Override
			Optional<Path> folder() {
				return Optional.of(app);
			}

			@Override
			void switchVersion(Runnable close) {
				switches.add(close);
			}
		};
		var build = new Properties();
		build.setProperty("version", "0.10.0");
		update = new SelfUpdate(properties, new Releases(properties, EDGE), launcher, EDGE, exit,
				new StaticApplicationContext(), Optional.of(new BuildProperties(build)));
	}

	/** F31: the card says when the volume's version runs instead of the image's. */
	@Test
	void saysWhenAVersionOfTheFolderRunsInsteadOfTheInstallationsOwn() {
		assertThat(update.view().selfUpdateNote()).isEqualTo("folder " + app);
		var launcher = new LauncherBridge() {

			@Override
			boolean present() {
				return true;
			}

			@Override
			Optional<String> startedVersion() {
				return Optional.of("0.10.0");
			}

			@Override
			Optional<String> installedVersion() {
				return Optional.of("0.9.0");
			}

			@Override
			Optional<Path> folder() {
				return Optional.of(app);
			}
		};
		var build = new Properties();
		build.setProperty("version", "0.10.0");
		var properties = new ReleaseProperties(false, URI.create("http://127.0.0.1:" + SERVER.port() + "/update.json"),
				URI.create("http://127.0.0.1:" + SERVER.port() + "/releases"), TestKeys.publicPem(TestKeys.KEY),
				List.of("127.0.0.1"), app, Duration.ofHours(24), Duration.ofMinutes(15), "scheduled",
				Duration.ofSeconds(30));
		var other = new SelfUpdate(properties, new Releases(properties, EDGE), launcher, EDGE, exit,
				new StaticApplicationContext(), Optional.of(new BuildProperties(build)));

		assertThat(other.view().selfUpdateNote())
			.isEqualTo("folder " + app + "; running 0.10.0 from it, the installation (its image) has 0.9.0");
	}

	@Test
	void downloadsAndVerifiesTheVersionBeforeAnUpdateToItAndHandsOverAtTheUpdate() throws IOException {
		MANIFEST.set(signed("0.11.0", 25, sha256(JAR), JAR.length));

		UpdateInstaller.Needs needs = update.prepare("0.11.0").block(WAIT);

		assertThat(needs).isEqualTo(new UpdateInstaller.Needs("0.10.0", "0.14"));
		Path folder = app.resolve("0.11.0");
		assertThat(folder.resolve(SelfUpdate.JAR)).hasBinaryContent(JAR);
		assertThat(Files.readString(folder.resolve(SelfUpdate.VERIFIED))).isEqualTo(sha256(JAR));
		assertThat(update.view().prepared()).containsExactly("0.11.0");

		update.stopFor("0.11.0");

		assertThat(Files.readString(app.resolve(SelfUpdate.CURRENT))).isEqualTo("0.11.0");
		assertThat(switches).hasSize(1);
		assertThat(exit.codes()).isEmpty();
	}

	@Test
	void refusesAWrongChecksumANewerJavaAnotherVersionAndAnUndoneOne() throws IOException {
		MANIFEST.set(signed("0.11.1", 25, "0".repeat(64), JAR.length));
		assertThatThrownBy(() -> update.prepare("0.11.1").block(WAIT))
			.isInstanceOf(UpdateInstaller.UpdateRefusedException.class)
			.hasMessageContaining("checksum");
		assertThat(app.resolve("0.11.1").resolve(SelfUpdate.JAR)).doesNotExist();

		MANIFEST.set(signed("0.12.0", 99, sha256(JAR), JAR.length));
		assertThatThrownBy(() -> update.prepare("0.12.0").block(WAIT)).hasMessageContaining("needs Java 99");

		MANIFEST.set(signed("0.12.1", 25, sha256(JAR), JAR.length));
		assertThatThrownBy(() -> update.prepare("0.12.2").block(WAIT)).hasMessageContaining("not 0.12.2");

		Files.createDirectories(app.resolve("0.12.1"));
		Files.writeString(app.resolve("0.12.1").resolve(SelfUpdate.BROKEN), "it did not start within 180 s");
		assertThatThrownBy(() -> update.prepare("0.12.1").block(WAIT)).hasMessageContaining("was undone");
		assertThat(update.undone("0.12.1").block(WAIT)).hasValueSatisfying(
				reason -> assertThat(reason).contains("did not start within 180 s"));
		assertThat(update.undone("0.10.0").block(WAIT)).as("it runs").isEmpty();
		assertThat(update.undone("0.11.0").block(WAIT)).as("its launcher started another version")
			.contains("the server still runs 0.10.0 instead of 0.11.0");
	}

	@Test
	void stopsForItsOperatorWithoutAVerifiedVersion() {
		update.stopFor(null);
		update.stopFor("0.13.0");
		assertThat(exit.codes()).containsExactly(0, 0);
		assertThat(switches).isEmpty();
	}

	@Test
	void earlyAccessLeavesOutSkippedUndoneAndOlderVersions() throws IOException {
		update.skip("0.11.0").block(WAIT);
		Files.createDirectories(app.resolve("0.12.0"));
		Files.writeString(app.resolve("0.12.0").resolve(SelfUpdate.BROKEN), "it threw");
		update.readFolders().block(WAIT);

		assertThat(update.leftOut("0.11.0")).as("skipped").isTrue();
		assertThat(update.leftOut("0.12.0")).as("undone").isTrue();
		assertThat(update.leftOut("0.9.0")).as("older").isTrue();
		assertThat(update.leftOut("0.12.1")).isFalse();
		assertThat(update.view().broken().reason()).isEqualTo("it threw");
	}

	private static byte[] signed(String version, int runtime, String sha256, long size) {
		return TestKeys.signed("""
				{"product": "server", "version": "%s", "published": "2026-12-20T10:00:00Z", "runtime": %d,
				 "protocol": "0.15", "client": "0.10.0", "minimumProtocol": "0.14",
				 "jar": {"url": "http://127.0.0.1:%d/server.jar", "sha256": "%s", "size": %d},
				 "notes": "https://example.org/notes"}
				""".formatted(version, runtime, SERVER.port(), sha256, size), TestKeys.KEY);
	}

	private static String sha256(byte[] content) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
