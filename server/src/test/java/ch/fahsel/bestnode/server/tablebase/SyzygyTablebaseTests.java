package ch.fahsel.bestnode.server.tablebase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The prober against values from an independent one (python-chess 1.11.2 over the full 3 to 5 piece set): the cases
 * in {@code syzygy-cases.json} need only the small tables in {@code syzygy/}; those in
 * {@code syzygy-full-cases.json} run when {@code BESTNODE_TEST_SYZYGY} names a directory with the full set (F16).
 */
class SyzygyTablebaseTests {

	/** The environment variable that names a directory with the full 3 to 5 piece WDL set. */
	static final String FULL_SET = "BESTNODE_TEST_SYZYGY";

	record Case(String fen, int wdl) {

		@Override
		public String toString() {
			return fen + " = " + wdl;
		}
	}

	static Path testTables() throws URISyntaxException {
		return TestTables.directory();
	}

	static Stream<Case> cases() throws IOException {
		return read("/syzygy-cases.json");
	}

	static Stream<Case> fullCases() throws IOException {
		return read("/syzygy-full-cases.json");
	}

	private static Stream<Case> read(String resource) throws IOException {
		try (InputStream in = SyzygyTablebaseTests.class.getResourceAsStream(resource)) {
			List<Case> cases = JsonMapper.builder().build().readValue(in, new TypeReference<List<Case>>() {
			});
			return cases.stream();
		}
	}

	/** The test tables hold the 3-piece set and some 4-piece tables: complete up to 3. */
	private static final class Holder {

		// the 4-piece tables of the test set are used although the 4-piece set is incomplete
		static final SyzygyTablebase TABLES = TestTables.all();
	}

	@ParameterizedTest
	@MethodSource("cases")
	void probesTheTestTables(Case expected) {
		assertThat(Holder.TABLES.probe(expected.fen())).contains(Wdl.of(expected.wdl()));
	}

	@ParameterizedTest
	@MethodSource("fullCases")
	void probesTheFullSet(Case expected) {
		String directory = System.getenv(FULL_SET);
		assumeTrue(directory != null && !directory.isBlank(), FULL_SET + " names no directory with the full set");
		assertThat(FullSet.tables(Path.of(directory)).probe(expected.fen())).contains(Wdl.of(expected.wdl()));
	}

	private static final class FullSet {

		private static SyzygyTablebase tables;

		static synchronized SyzygyTablebase tables(Path directory) {
			if (tables == null) {
				tables = SyzygyTablebase.open(List.of(directory), 7);
				assertThat(tables.pieces()).isGreaterThanOrEqualTo(5);
			}
			return tables;
		}
	}

	@Test
	void findsTheLargestCompleteSet(@TempDir Path directory) throws IOException, URISyntaxException {
		for (String name : Material.tables(3)) {
			copy(name, directory);
		}
		copy("KRvKR", directory);
		assertThat(SyzygyTablebase.open(List.of(directory), 7).pieces()).isEqualTo(3);
		assertThat(SyzygyTablebase.open(List.of(directory), 7).summary())
			.isEqualTo("Syzygy WDL tables complete up to 3 pieces (6 files in 1 directory)");
	}

	@Test
	void findsNoSetWithoutAll3PieceTables(@TempDir Path directory) throws IOException, URISyntaxException {
		copy("KQvK", directory);
		assertThat(SyzygyTablebase.open(List.of(directory), 7).pieces()).isZero();
	}

	@Test
	void aFileThatCannotBeReadCostsOnlyItsOwnTable(@TempDir Path directory) throws IOException, URISyntaxException {
		for (String name : Material.tables(3)) {
			copy(name, directory);
		}
		Files.createSymbolicLink(directory.resolve("KRvKR.rtbw"), directory.resolve("missing.rtbw"));
		assertThat(SyzygyTablebase.open(List.of(directory), 7).pieces()).isEqualTo(3);
	}

	@Test
	void capsTheSet(@TempDir Path directory) throws IOException, URISyntaxException {
		for (String name : Material.tables(3)) {
			copy(name, directory);
		}
		assertThat(SyzygyTablebase.open(List.of(directory), 2).pieces()).isZero();
	}

	@Test
	void ignoresAFileCutShort(@TempDir Path directory) throws IOException, URISyntaxException {
		for (String name : Material.tables(3)) {
			copy(name, directory);
		}
		Path cut = directory.resolve("KQvK.rtbw");
		byte[] bytes = Files.readAllBytes(cut);
		Files.write(cut, java.util.Arrays.copyOf(bytes, bytes.length - 1));
		assertThat(SyzygyTablebase.open(List.of(directory), 7).pieces()).isZero();
	}

	@Test
	void aBrokenTableDecidesNothing(@TempDir Path directory) throws IOException, URISyntaxException {
		for (String name : Material.tables(3)) {
			copy(name, directory);
		}
		Path broken = directory.resolve("KRvK.rtbw");
		byte[] bytes = Files.readAllBytes(broken);
		bytes[0] = 0;
		Files.write(broken, bytes);
		SyzygyTablebase tables = SyzygyTablebase.open(List.of(directory), 7);
		assertThat(tables.probe("8/8/8/8/8/2k5/8/K6R w - - 0 1")).isEmpty();
		assertThat(tables.probe("8/8/8/8/8/2k5/8/K6Q w - - 0 1")).contains(Wdl.WIN);
	}

	@Test
	void missingDirectoriesFindNothing() {
		assertThat(SyzygyTablebase.open(List.of(Path.of("/does/not/exist")), 7).pieces()).isZero();
	}

	@Test
	void doesNotProbeCastlingRightsOrTooManyPieces() {
		assertThat(Holder.TABLES.probe("8/8/8/8/8/2k5/8/R3K3 w Q - 0 1")).isEmpty();
		assertThat(Holder.TABLES.probe("8/8/8/8/8/2k5/8/R3K3 w - - 0 1")).contains(Wdl.WIN);
		assertThat(SyzygyTablebase.probeable("8/8/8/8/8/2k5/8/R3K3 w Q - 0 1", 7)).isFalse();
		assertThat(SyzygyTablebase.probeable("8/8/8/8/8/2k5/8/R3K3 w - - 0 1", 3)).isTrue();
		assertThat(SyzygyTablebase.probeable("8/8/8/8/8/2k5/8/RR2K3 w - - 0 1", 3)).isFalse();
	}

	@Test
	void namesTheMaterialWhiteFirst() {
		assertThat(SyzygyTablebase.material("8/8/8/8/8/2k5/2r5/R3K3 w - - 0 1")).isEqualTo("KRvKR");
		assertThat(SyzygyTablebase.material("8/8/8/8/8/2kp4/2r5/4K3 w - - 0 1")).isEqualTo("KvKRP");
	}

	@Test
	void knowsEveryTableName() {
		assertThat(Material.tables(3)).hasSize(5);
		assertThat(Material.tables(4)).hasSize(30);
		assertThat(Material.tables(5)).hasSize(110);
		assertThat(Material.tables(6)).hasSize(365);
		assertThat(Material.tables(7)).hasSize(1001);
		assertThat(Optional.of(Material.tables(5))).hasValueSatisfying(names -> assertThat(names).contains("KRPvKR"));
	}

	private static void copy(String name, Path directory) throws IOException, URISyntaxException {
		Path source = testTables().resolve(name + ".rtbw");
		Files.copy(source, directory.resolve(name + ".rtbw"));
	}
}
