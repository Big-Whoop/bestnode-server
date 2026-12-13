package ch.fahsel.bestnode.server.tablebase;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;

/** The small Syzygy tables of the test resources ({@code syzygy/}): the 3-piece set and some 4-piece tables. */
public final class TestTables {

	private TestTables() {
	}

	/** The directory of the test tables. */
	public static Path directory() {
		try {
			return Path.of(TestTables.class.getResource("/syzygy").toURI());
		}
		catch (URISyntaxException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Every test table, also those of the incomplete 4-piece set. */
	public static SyzygyTablebase all() {
		return SyzygyTablebase.openAll(List.of(directory()));
	}
}
