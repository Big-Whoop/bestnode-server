package ch.fahsel.bestnode.server.tablebase;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Syzygy WDL files the server downloads (F32, ADR 0050), with the size and SHA-256 that every downloaded file must
 * have; shipped with the release ({@code tablebase/syzygy-wdl.tsv}), never read from a mirror.
 */
public final class SyzygyFiles {

	/** The resource with the list. */
	static final String RESOURCE = "/tablebase/syzygy-wdl.tsv";

	/** The levels the card offers: 3 to 5 and 3 to 6 pieces. */
	public static final List<Integer> LEVELS = List.of(5, 6);

	private final List<Entry> entries;

	SyzygyFiles(List<Entry> entries) {
		this.entries = List.copyOf(entries);
	}

	/** The list shipped with the server. */
	public static SyzygyFiles shipped() {
		try (InputStream in = SyzygyFiles.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				throw new TablebaseException("the server has no " + RESOURCE);
			}
			return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Lines {@code table TAB level TAB bytes TAB sha256}; {@code #} starts a comment. */
	static SyzygyFiles parse(List<String> lines) {
		List<Entry> entries = new ArrayList<>();
		for (String line : lines) {
			if (line.isBlank() || line.startsWith("#")) {
				continue;
			}
			String[] fields = line.strip().split("\t");
			if (fields.length != 4) {
				throw new TablebaseException("not a line of the tablebase list: " + line);
			}
			entries.add(new Entry(fields[0], Integer.parseInt(fields[1]), Long.parseLong(fields[2]),
					fields[3].toLowerCase(Locale.ROOT)));
		}
		return new SyzygyFiles(entries);
	}

	/** Every file, level 5 first. */
	public List<Entry> entries() {
		return entries;
	}

	/** The files of one level: 5 for 3 to 5 pieces, 6 for the 6-piece tables alone. */
	public List<Entry> level(int level) {
		return entries.stream().filter(entry -> entry.level() == level).toList();
	}

	/** The files a target needs: all levels up to it. */
	public List<Entry> upTo(int target) {
		return entries.stream().filter(entry -> entry.level() <= target).toList();
	}

	/**
	 * A WDL file.
	 *
	 * @param table its table, {@code KRPvKR}
	 * @param level 5 for 3 to 5 pieces, 6 for 6 pieces
	 * @param size its size in bytes
	 * @param sha256 its SHA-256, lower-case hex
	 */
	public record Entry(String table, int level, long size, String sha256) {

		/** Its file name, {@code KRPvKR.rtbw}. */
		public String file() {
			return table + ".rtbw";
		}
	}
}
