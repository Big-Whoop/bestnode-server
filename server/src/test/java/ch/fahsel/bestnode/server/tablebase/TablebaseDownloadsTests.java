package ch.fahsel.bestnode.server.tablebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.tablebase.TablebaseDownloadStore.Download;
import ch.fahsel.bestnode.server.tablebase.TablebaseDownloadStore.State;
import io.netty.handler.codec.http.HttpHeaderNames;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.unit.DataSize;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerRequest;
import reactor.netty.http.server.HttpServerResponse;

/**
 * The server downloads Syzygy tables itself (F32), here from a mirror on the loopback interface that serves the test
 * tables: the 3-piece set as the list's level 5 and three 4-piece tables as its level 6, so that the first level
 * makes the server's tables complete up to 3 pieces.
 */
@SpringBootTest
class TablebaseDownloadsTests {

	private static final Duration WAIT = Duration.ofSeconds(20);

	private static final List<String> THREE = List.of("KBvK", "KNvK", "KPvK", "KQvK", "KRvK");

	private static final List<String> FOUR = List.of("KPvKP", "KQvKR", "KRvKR");

	private static final SyzygyFiles LIST = list();

	/** What the mirror was asked for: {@code KPvK.rtbw} or, with a range, {@code KPvK.rtbw bytes=100-}. */
	private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();

	/** How the mirror answers for a file, by its name; a file without an entry is served as it is. */
	private static final Map<String, String> ANSWERS = new ConcurrentHashMap<>();

	/** The pieces the server's tables had whenever the mirror was asked for a file. */
	private static final Map<String, Integer> PIECES_AT_REQUEST = new ConcurrentHashMap<>();

	private static volatile Tablebases watched;

	private static final DisposableServer MIRROR = HttpServer.create()
		.host("127.0.0.1")
		.port(0)
		.route(routes -> routes.get("/good/{level}/{file}", TablebaseDownloadsTests::serve)
			.get("/bad/{level}/{file}", (request, response) -> {
				REQUESTS.add("bad " + request.param("file"));
				byte[] table = table(request.param("file"));
				table[table.length / 2] ^= 1;
				return response.sendByteArray(Mono.just(table));
			})
			.get("/elsewhere/{level}/{file}", (request, response) -> response
				.sendRedirect("http://localhost:" + request.hostPort() + "/good/x/" + request.param("file"))))
		.bindNow();

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Autowired
	private TablebaseDownloadStore store;

	@Autowired
	private BlockingEdge edge;

	@Autowired
	private DatabaseClient database;

	@TempDir
	Path folder;

	@TempDir
	Path operators;

	private final List<TablebaseDownloads> started = new ArrayList<>();

	private Tablebases tablebases;

	@AfterAll
	static void close() {
		MIRROR.disposeNow();
	}

	@BeforeEach
	void nothingAskedFor() {
		REQUESTS.clear();
		ANSWERS.clear();
		PIECES_AT_REQUEST.clear();
		database.sql("delete from tablebase_download").then().block(WAIT);
	}

	@AfterEach
	void stop() {
		started.forEach(TablebaseDownloads::stop);
	}

	@Test
	void theShippedListHasTheTablesOfThreeToSixPiecesWithTheirSizes() {
		SyzygyFiles shipped = SyzygyFiles.shipped();

		assertThat(shipped.level(5)).hasSize(145);
		assertThat(shipped.level(6)).hasSize(365);
		assertThat(shipped.level(5).stream().mapToLong(SyzygyFiles.Entry::size).sum() >> 20).isEqualTo(377);
		assertThat(shipped.level(6).stream().mapToLong(SyzygyFiles.Entry::size).sum() / (double) (1L << 30))
			.isBetween(67.8, 67.9);
		List<String> names = new ArrayList<>();
		for (int pieces = 3; pieces <= 6; pieces++) {
			names.addAll(Material.tables(pieces));
		}
		assertThat(shipped.entries()).extracting(SyzygyFiles.Entry::table).containsExactlyInAnyOrderElementsOf(names);
		assertThat(shipped.entries()).allSatisfy(entry -> {
			assertThat(entry.sha256()).matches("[0-9a-f]{64}");
			assertThat(entry.size() % 64).isEqualTo(16);
			assertThat(entry.level()).isEqualTo(Material.pieces(entry.table()) <= 5 ? 5 : 6);
		});
		// the test tables are the real ones: the list knows their checksums
		assertThat(shipped.entries()).filteredOn(entry -> entry.table().equals("KPvK"))
			.singleElement()
			.extracting(SyzygyFiles.Entry::sha256)
			.isEqualTo(LIST.entries().get(2).sha256());
	}

	@Test
	void downloadsWhatIsMissingOneFileAtATimeAndUsesTheLevelWithoutARestart() {
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		String won = "8/8/8/8/8/2k5/2q5/K7 b - - 0 1";
		assertThat(tablebases.current().probe(won)).isEmpty();

		TablebaseDownloadView asked = downloads.target(5).block(WAIT);
		assertThat(asked.state()).isEqualTo("downloading");
		TablebaseDownloadView done = await(downloads, view -> view.state().equals("done"));

		assertThat(done.available()).isEqualTo(3);
		assertThat(done.levels().get(0)).satisfies(level -> {
			assertThat(level.present()).isEqualTo(5);
			assertThat(level.downloaded()).isEqualTo(5);
		});
		assertThat(done.levels().get(1).present()).isZero();
		assertThat(REQUESTS).containsExactlyElementsOf(THREE.stream().map(name -> name + ".rtbw").toList());
		assertThat(folder.resolve("KQvK.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KQvK.rtbw"));
		assertThat(folder.resolve(TablebaseFolder.PARTIAL)).isEmptyDirectory();
		// a game that began before the download is decided by the table that came with it
		assertThat(tablebases.current().pieces()).isEqualTo(3);
		assertThat(tablebases.current().probe(won)).contains(Wdl.WIN);
		assertThat(tablebases.pieces().block(WAIT)).isEqualTo(3);
	}

	@Test
	void theFirstLevelIsInUseBeforeTheSecondBegins() {
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(6).block(WAIT);
		TablebaseDownloadView done = await(downloads, view -> view.state().equals("done"));

		assertThat(THREE).allSatisfy(name -> assertThat(PIECES_AT_REQUEST.get(name + ".rtbw")).isZero());
		assertThat(FOUR).allSatisfy(name -> assertThat(PIECES_AT_REQUEST.get(name + ".rtbw")).isEqualTo(3));
		assertThat(done.levels().get(1).present()).isEqualTo(3);
		// three 4-piece tables are not the 4-piece set: a partial level is never used
		assertThat(done.available()).isEqualTo(3);
		assertThat(done.levels().get(1).active()).isFalse();
	}

	@Test
	void aFileThatDoesNotMatchItsChecksumIsNeverKeptAndTheNextMirrorIsTried() {
		TablebaseDownloads downloads = downloads(List.of(mirror("bad"), mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		assertThat(REQUESTS.stream().filter("bad KBvK.rtbw"::equals)).hasSize(3);
		assertThat(REQUESTS).contains("KBvK.rtbw");
		assertThat(folder.resolve("KBvK.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KBvK.rtbw"));
	}

	@Test
	void withNoMirrorThatDeliversTheTableTheDownloadFailsAndKeepsNothingOfIt() {
		TablebaseDownloads downloads = downloads(List.of(mirror("bad")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		TablebaseDownloadView failed = await(downloads, view -> view.state().equals("failed"));

		assertThat(failed.error()).isEqualTo("KBvK.rtbw does not match its SHA-256; nothing was kept");
		assertThat(folder.resolve("KBvK.rtbw")).doesNotExist();
		assertThat(folder.resolve(TablebaseFolder.PARTIAL).resolve("KBvK.rtbw")).doesNotExist();
		assertThat(tablebases.current().pieces()).isZero();
	}

	@Test
	void aTransferCutInTheMiddleIsContinuedWithARangeRequest() throws IOException {
		ANSWERS.put("KPvK.rtbw", "cut");
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		TablebaseDownloadView failed = await(downloads, view -> view.state().equals("failed"));

		assertThat(failed.error()).isEqualTo("127.0.0.1: the connection broke");
		Path partial = folder.resolve(TablebaseFolder.PARTIAL).resolve("KPvK.rtbw");
		assertThat(Files.size(partial)).isEqualTo(3912);
		assertThat(folder.resolve("KPvK.rtbw")).doesNotExist();

		ANSWERS.clear();
		downloads.resume().block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		assertThat(REQUESTS).contains("KPvK.rtbw bytes=3912-");
		assertThat(folder.resolve("KPvK.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KPvK.rtbw"));
	}

	@Test
	void aMirrorThatSendsTheWholeFileInsteadOfTheRestReplacesWhatWasBegun() throws IOException {
		Files.createDirectories(folder.resolve(TablebaseFolder.PARTIAL));
		Files.write(folder.resolve(TablebaseFolder.PARTIAL).resolve("KPvK.rtbw"), new byte[1000]);
		ANSWERS.put("KPvK.rtbw", "whole");
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		assertThat(REQUESTS).contains("KPvK.rtbw bytes=1000-");
		assertThat(folder.resolve("KPvK.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KPvK.rtbw"));
	}

	@Test
	void aServerStoppedDuringADownloadContinuesItAfterTheStart() {
		ANSWERS.put("KQvK.rtbw", "cut");
		TablebaseDownloads first = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		first.target(5).block(WAIT);
		await(first, view -> view.state().equals("failed"));
		first.stop();
		// as if it had been stopped in the middle: the download is still asked for, a partial file is there
		store.save(new Download(5, State.DOWNLOADING, null, Instant.now())).block(WAIT);
		ANSWERS.clear();
		REQUESTS.clear();

		TablebaseDownloads second = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		TablebaseDownloadView done = await(second, view -> view.state().equals("done"));

		assertThat(done.available()).isEqualTo(3);
		assertThat(REQUESTS).containsExactly("KQvK.rtbw bytes=136-", "KRvK.rtbw");
	}

	@Test
	void aTargetThatDoesNotFitIsRefusedBeforeTheFirstByte() {
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofTerabytes(1_000_000), null);

		assertThatThrownBy(() -> downloads.target(5).block(WAIT)).isInstanceOf(TablebaseDownloadException.class)
			.hasMessageMatching("Needs 8 KiB plus 1024000000\\.0 GiB to stay free, .* are free\\.");

		assertThat(REQUESTS).isEmpty();
		assertThat(downloads.view().block(WAIT).state()).isEqualTo("idle");
	}

	@Test
	void aDiskTooFullForTheNextFileStopsTheDownloadAndKeepsTheCompleteFiles() {
		TablebaseDownloads generous = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		generous.target(5).block(WAIT);
		await(generous, view -> view.state().equals("done"));
		generous.stop();

		// the disk is now "too full" for the next level
		store.save(new Download(6, State.DOWNLOADING, null, Instant.now())).block(WAIT);
		TablebaseDownloads tight = downloads(List.of(mirror("good")), DataSize.ofTerabytes(1_000_000), null);
		TablebaseDownloadView failed = await(tight, view -> view.state().equals("failed"));

		assertThat(failed.error()).startsWith("Needs 272 KiB plus ");
		assertThat(failed.levels().get(0).present()).isEqualTo(5);
		assertThat(failed.available()).isEqualTo(3);
	}

	@Test
	void tablesOfTheOperatorAreNotDownloadedAgainAndNeverDeleted() throws IOException {
		for (String name : THREE) {
			Files.copy(TestTables.directory().resolve(name + ".rtbw"), operators.resolve(name + ".rtbw"));
		}
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(6).block(WAIT);
		TablebaseDownloadView done = await(downloads, view -> view.state().equals("done"));

		assertThat(REQUESTS).containsExactlyElementsOf(FOUR.stream().map(name -> name + ".rtbw").toList());
		assertThat(done.levels().get(0).present()).isEqualTo(5);
		assertThat(done.levels().get(0).downloaded()).isZero();
		assertThat(done.levels().get(1).downloaded()).isEqualTo(3);

		downloads.target(0).block(WAIT);
		await(downloads, view -> view.levels().get(1).present() == 0);

		assertThat(tables(folder)).isEmpty();
		assertThat(tables(operators)).hasSize(5);
		assertThat(tablebases.current().pieces()).isEqualTo(3);
	}

	@Test
	void removeTakesTheTablesOutOfUseAndDeletesOnlyTheLevelAboveTheTarget() {
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		downloads.target(6).block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		downloads.target(5).block(WAIT);
		TablebaseDownloadView kept = await(downloads,
				view -> view.state().equals("done") && view.levels().get(1).present() == 0);

		assertThat(kept.target()).isEqualTo(5);
		assertThat(tables(folder)).containsExactlyInAnyOrderElementsOf(THREE.stream().map(name -> name + ".rtbw").toList());
		assertThat(kept.available()).isEqualTo(3);

		downloads.target(0).block(WAIT);
		// the stream sets the tables aside and deletes them after the view counts them gone: wait for the end state
		TablebaseDownloadView none = await(downloads, view -> view.levels().get(0).present() == 0
				&& view.state().equals("idle") && view.available() == 0 && tables(folder).isEmpty()
				&& Files.notExists(folder.resolve(TablebaseFolder.REMOVED)));

		assertThat(none.state()).isEqualTo("idle");
		assertThat(tables(folder)).isEmpty();
		assertThat(folder.resolve(TablebaseFolder.REMOVED)).doesNotExist();
		assertThat(tablebases.current().probe("8/8/8/8/8/2k5/2q5/K7 b - - 0 1")).isEmpty();
	}

	@Test
	void pauseKeepsWhatWasBegunAndResumeContinuesIt() {
		// with a rate limit the file is written in small pieces, so that some of it is there when the mirror stalls
		ANSWERS.put("KPvKP.rtbw", "slow");
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), DataSize.ofBytes(400_000));
		downloads.target(6).block(WAIT);
		await(downloads, view -> view.current() != null && view.current().name().equals("KPvKP.rtbw")
				&& view.current().received() > 0);

		TablebaseDownloadView paused = downloads.pause().block(WAIT);

		assertThat(paused.state()).isEqualTo("paused");
		assertThat(folder.resolve("KPvKP.rtbw")).doesNotExist();
		assertThat(folder.resolve(TablebaseFolder.PARTIAL).resolve("KPvKP.rtbw")).exists();
		assertThatThrownBy(() -> downloads.pause().block(WAIT)).hasMessage("no download is running");

		ANSWERS.clear();
		downloads.resume().block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		assertThat(REQUESTS.stream().filter(request -> request.startsWith("KPvKP.rtbw bytes="))).hasSize(1);
		assertThat(folder.resolve("KPvKP.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KPvKP.rtbw"));
	}

	@Test
	void theRateLimitSlowsTheTransfer() {
		// KPvKP has 245328 bytes: at 100 kB/s it takes about 2.4 s
		for (String name : THREE) {
			copy(name, folder);
		}
		for (String name : List.of("KQvKR", "KRvKR")) {
			copy(name, folder);
		}
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), DataSize.ofBytes(100_000));
		long started = System.nanoTime();

		downloads.target(6).block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		double seconds = (System.nanoTime() - started) / 1e9;
		assertThat(REQUESTS).containsExactly("KPvKP.rtbw");
		assertThat(245_328 / seconds).isBetween(90_000.0, 110_000.0);
	}

	@Test
	void checkFilesFindsATableThatIsNotTheOneOfTheListAndDownloadsItAgain() throws IOException {
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		downloads.target(5).block(WAIT);
		await(downloads, view -> view.state().equals("done"));
		byte[] damaged = Files.readAllBytes(folder.resolve("KPvK.rtbw"));
		damaged[100] ^= 1;
		Files.write(folder.resolve("KPvK.rtbw"), damaged);
		REQUESTS.clear();

		downloads.check().block(WAIT);
		await(downloads, view -> view.state().equals("done") && !REQUESTS.isEmpty());

		assertThat(REQUESTS).containsExactly("KPvK.rtbw");
		assertThat(folder.resolve("KPvK.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KPvK.rtbw"));
	}

	@Test
	void onlyTheHostsOfTheMirrorsAreAsked() {
		// the mirror redirects to "localhost", which is not the mirror's host 127.0.0.1
		TablebaseDownloads downloads = downloads(List.of(mirror("elsewhere")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		TablebaseDownloadView failed = await(downloads, view -> view.state().equals("failed"));

		assertThat(failed.error()).startsWith("127.0.0.1 redirects to a host that is not a configured mirror");
		assertThat(REQUESTS).isEmpty();
		assertThatThrownBy(() -> new TablebaseDownloadProperties("x", List.of("http://example.org/{level}/"), null, null,
				null, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new TablebaseDownloadProperties("x", List.of("ftp://localhost/{level}/"), null, null,
				null, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void aFileThatNoMirrorDeliversIsTriedAgainAfterAWhile() {
		ANSWERS.put("KPvK.rtbw", "cut twice");
		TablebaseDownloads downloads = downloads(folder, List.of(mirror("good")), DataSize.ofBytes(0), null,
				Duration.ofSeconds(10));

		downloads.target(5).block(WAIT);
		await(downloads, view -> view.state().equals("done"));

		// by itself, without Resume: the whole file, its rest, and the rest again
		assertThat(REQUESTS.stream().filter(request -> request.startsWith("KPvK.rtbw")))
			.containsExactly("KPvK.rtbw", "KPvK.rtbw bytes=3912-", "KPvK.rtbw bytes=3912-");
		assertThat(folder.resolve("KPvK.rtbw")).hasSameBinaryContentAs(TestTables.directory().resolve("KPvK.rtbw"));
	}

	@Test
	void aFileThatKeepsFailingEndsTheDownloadOnceItWasTriedForLongEnough() {
		ANSWERS.put("KBvK.rtbw", "416");
		TablebaseDownloads downloads = downloads(folder, List.of(mirror("good")), DataSize.ofBytes(0), null,
				Duration.ofSeconds(1));

		downloads.target(5).block(WAIT);
		TablebaseDownloadView failed = await(downloads, view -> view.state().equals("failed"));

		assertThat(failed.error()).isEqualTo("127.0.0.1 answered 416 to the rest of KBvK.rtbw, retried for 1 second");
		assertThat(REQUESTS.size()).isGreaterThan(2);
	}

	@Test
	void aMirrorWithoutTheRestOfAFileMakesItStartOver() throws IOException {
		Files.createDirectories(folder.resolve(TablebaseFolder.PARTIAL));
		Files.write(folder.resolve(TablebaseFolder.PARTIAL).resolve("KPvK.rtbw"), new byte[1000]);
		ANSWERS.put("KPvK.rtbw", "416");
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		await(downloads, view -> view.state().equals("failed"));

		assertThat(folder.resolve(TablebaseFolder.PARTIAL).resolve("KPvK.rtbw")).doesNotExist();
	}

	@Test
	void aMirrorThatSendsMoreThanTheTableIsCutOffAtItsSize() {
		ANSWERS.put("KPvK.rtbw", "more");
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);

		downloads.target(5).block(WAIT);
		TablebaseDownloadView failed = await(downloads, view -> view.state().equals("failed"));

		assertThat(failed.error()).isEqualTo("127.0.0.1 sends more than the 7824 bytes of KPvK.rtbw");
		assertThat(folder.resolve("KPvK.rtbw")).doesNotExist();
	}

	@Test
	void aFolderThatIsADirectoryOfTheOperatorTurnsDownloadsOffAndItsTablesStay() {
		for (String name : THREE) {
			copy(name, operators);
		}
		TablebaseDownloads downloads = downloads(operators, List.of(mirror("good")), DataSize.ofBytes(0), null,
				Duration.ZERO);

		TablebaseDownloadView view = downloads.view().block(WAIT);

		assertThat(view.writable()).isFalse();
		assertThat(view.off()).contains("is or shares a directory of bestnode.tablebases.syzygy-paths");
		assertThatThrownBy(() -> downloads.target(0).block(WAIT)).isInstanceOf(TablebaseDownloadException.class)
			.hasMessageStartingWith("downloads are off: ");
		assertThatThrownBy(() -> downloads.target(5).block(WAIT)).isInstanceOf(TablebaseDownloadException.class);
		assertThat(tables(operators)).hasSize(5);
		assertThat(REQUESTS).isEmpty();
		// the same for a folder inside one
		TablebaseDownloads nested = downloads(operators.resolve("downloads"), List.of(mirror("good")), DataSize.ofBytes(0),
				null, Duration.ZERO);
		assertThat(nested.view().block(WAIT).off()).contains("is or shares a directory");
		assertThat(operators.resolve("downloads")).doesNotExist();
	}

	@Test
	void aFolderThatCannotBeWrittenToTurnsDownloadsOff() throws IOException {
		Path file = Files.writeString(folder.resolve("a-file"), "not a folder");
		TablebaseDownloads downloads = downloads(file.resolve("syzygy"), List.of(mirror("good")), DataSize.ofBytes(0), null,
				Duration.ZERO);

		TablebaseDownloadView view = downloads.view().block(WAIT);

		assertThat(view.writable()).isFalse();
		assertThat(view.off()).isEqualTo("the folder " + file.resolve("syzygy") + " is not writable");
		assertThatThrownBy(() -> downloads.target(5).block(WAIT)).isInstanceOf(TablebaseDownloadException.class)
			.hasMessage("downloads are off: the folder " + file.resolve("syzygy") + " is not writable");
	}

	@Test
	void tablesPutIntoTheFolderByHandStayUnlessTheTargetIsLowered() {
		store.save(new Download(5, State.DONE, null, Instant.now())).block(WAIT);
		for (String name : FOUR) {
			copy(name, folder);
		}

		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), null);
		await(downloads, view -> view.levels().get(1).present() == 3);
		assertThat(tables(folder)).hasSize(3);

		// raising the target keeps them too, and takes them as what they are once checked
		downloads.target(6).block(WAIT);
		TablebaseDownloadView done = await(downloads, view -> view.state().equals("done"));
		assertThat(done.levels().get(1).downloaded()).isEqualTo(3);
		assertThat(REQUESTS).containsExactlyElementsOf(THREE.stream().map(name -> name + ".rtbw").toList());
	}

	@Test
	void pausingInTheMiddleOfWritingDropsNoError() {
		// small pieces at a low rate: the pause comes while the file is being written or the stream waits
		TablebaseDownloads downloads = downloads(List.of(mirror("good")), DataSize.ofBytes(0), DataSize.ofBytes(40_000));
		for (String name : THREE) {
			copy(name, folder);
		}
		downloads.target(6).block(WAIT);
		for (int round = 0; round < 5; round++) {
			await(downloads, view -> view.state().equals("done") || view.current() != null && view.current().received() > 0);
			if (downloads.view().block(WAIT).state().equals("done")) {
				break;
			}
			downloads.pause().onErrorResume(TablebaseDownloadException.class, done -> downloads.view()).block(WAIT);
			downloads.resume().onErrorResume(TablebaseDownloadException.class, done -> downloads.view()).block(WAIT);
		}
		await(downloads, view -> view.state().equals("done"));

		assertThat(FOUR).allSatisfy(name -> assertThat(folder.resolve(name + ".rtbw"))
			.hasSameBinaryContentAs(TestTables.directory().resolve(name + ".rtbw")));
	}

	@Test
	void withoutAFolderDownloadsAreOff() {
		var properties = new TablebaseDownloadProperties("", List.of(mirror("good")), null, null, Duration.ZERO, null);
		var tables = new TablebaseProperties(List.of(), 7);
		var none = new TablebaseDownloads(properties, tables, store, new Tablebases(tables, properties, edge),
				new TablebaseMirrors(properties, edge), edge, LIST);
		none.start();

		TablebaseDownloadView view = none.view().block(WAIT);

		assertThat(view.writable()).isFalse();
		assertThat(view.off()).isEqualTo("no download folder is configured");
		assertThat(none.isRunning()).isFalse();
		assertThatThrownBy(() -> none.target(5).block(WAIT)).isInstanceOf(TablebaseDownloadException.class)
			.hasMessage("downloads are off: no download folder is configured");
	}

	private TablebaseDownloads downloads(List<String> mirrors, DataSize minFree, DataSize maxRate) {
		return downloads(folder, mirrors, minFree, maxRate, Duration.ZERO);
	}

	private TablebaseDownloads downloads(Path folder, List<String> mirrors, DataSize minFree, DataSize maxRate,
			Duration retryFor) {
		var properties = new TablebaseDownloadProperties(folder.toString(), mirrors, minFree, maxRate, retryFor,
				List.of(Duration.ofMillis(100), Duration.ofMillis(200)));
		var tables = new TablebaseProperties(List.of(operators), 7);
		tablebases = new Tablebases(tables, properties, edge);
		tablebases.start();
		watched = tablebases;
		var downloads = new TablebaseDownloads(properties, tables, store, tablebases,
				new TablebaseMirrors(properties, edge), edge, LIST);
		downloads.start();
		started.add(downloads);
		return downloads;
	}

	private static TablebaseDownloadView await(TablebaseDownloads downloads, Predicate<TablebaseDownloadView> reached) {
		// a slow view (a busy CI runner) must not let the ticks pile up: interval fails with an overflow then
		return Flux.interval(Duration.ofMillis(20))
			.onBackpressureDrop()
			.concatMap(tick -> downloads.view(), 1)
			.filter(reached)
			.blockFirst(WAIT);
	}

	private static String mirror(String path) {
		return "http://127.0.0.1:" + MIRROR.port() + "/" + path + "/{level}/";
	}

	private static Publisher<Void> serve(HttpServerRequest request, HttpServerResponse response) {
		String file = request.param("file");
		String range = request.requestHeaders().get(HttpHeaderNames.RANGE);
		REQUESTS.add(range == null ? file : file + " " + range);
		PIECES_AT_REQUEST.put(file, watched.current().pieces());
		byte[] table = table(file);
		String answer = ANSWERS.getOrDefault(file, "");
		if (answer.equals("cut twice")) {
			// the first two transfers break, the third goes through
			answer = REQUESTS.stream().filter(asked -> asked.startsWith(file)).count() <= 2 ? "cut" : "";
		}
		if (answer.equals("416")) {
			return response.status(416).send();
		}
		if (answer.equals("more")) {
			return response.sendByteArray(Mono.just(Arrays.copyOf(table, table.length + 64)));
		}
		if (answer.equals("cut")) {
			// half of the file, then the connection breaks
			byte[] half = Arrays.copyOf(table, table.length / 2);
			return response.sendByteArray(Flux.concat(Mono.just(half),
					Mono.delay(Duration.ofMillis(200)).then(Mono.error(new IllegalStateException("cut")))));
		}
		if (answer.equals("slow")) {
			byte[] half = Arrays.copyOf(table, table.length / 2);
			return response.sendByteArray(Flux.concat(Mono.just(half), Mono.never()));
		}
		if (range != null && !answer.equals("whole")) {
			int from = Integer.parseInt(range.substring("bytes=".length(), range.length() - 1));
			return response.status(206).sendByteArray(Mono.just(Arrays.copyOfRange(table, from, table.length)));
		}
		return response.sendByteArray(Mono.just(table));
	}

	private static byte[] table(String file) {
		try {
			return Files.readAllBytes(TestTables.directory().resolve(file));
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void copy(String name, Path to) {
		try {
			Files.copy(TestTables.directory().resolve(name + ".rtbw"), to.resolve(name + ".rtbw"));
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static List<String> tables(Path directory) {
		try (Stream<Path> entries = Files.list(directory)) {
			return entries.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".rtbw")).toList();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** The test tables as a list: the 3-piece set as level 5, the 4-piece tables as level 6. */
	private static SyzygyFiles list() {
		List<SyzygyFiles.Entry> entries = new ArrayList<>();
		try {
			for (String name : THREE) {
				Path file = TestTables.directory().resolve(name + ".rtbw");
				entries.add(new SyzygyFiles.Entry(name, 5, Files.size(file), TablebaseFolder.sha256(file)));
			}
			for (String name : FOUR) {
				Path file = TestTables.directory().resolve(name + ".rtbw");
				entries.add(new SyzygyFiles.Entry(name, 6, Files.size(file), TablebaseFolder.sha256(file)));
			}
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return new SyzygyFiles(entries);
	}
}
