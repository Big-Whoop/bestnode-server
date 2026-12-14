package ch.fahsel.bestnode.server.tablebase;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The files of the download folder (F32): complete, verified tables in the folder itself, where F16 lists them; what is
 * being downloaded in {@code .partial/}; what is being removed in {@code .removed/}; and {@code .verified}, the names
 * of the tables whose SHA-256 was checked against the shipped list, so that 68 GiB are not hashed at every start.
 * <p>
 * Everything here reads or writes files and runs only off the event loop, on the scheduler of {@code BlockingEdge}.
 */
final class TablebaseFolder {

	private static final Logger LOG = LoggerFactory.getLogger(TablebaseFolder.class);

	static final String PARTIAL = ".partial";

	static final String REMOVED = ".removed";

	static final String VERIFIED = ".verified";

	private final Path folder;

	private final List<Path> others;

	private final SyzygyFiles files;

	/** The first line of {@code .verified}: which list the names were checked against. */
	private final String listMark;

	TablebaseFolder(Path folder, List<Path> others, SyzygyFiles files) {
		this.folder = folder;
		this.others = List.copyOf(others);
		this.files = files;
		MessageDigest digest = sha256();
		for (SyzygyFiles.Entry entry : files.entries()) {
			digest.update((entry.table() + entry.size() + entry.sha256()).getBytes(StandardCharsets.UTF_8));
		}
		this.listMark = "# list " + HexFormat.of().formatHex(digest.digest());
	}

	Path folder() {
		return folder;
	}

	Path partial(SyzygyFiles.Entry entry) {
		return folder.resolve(PARTIAL).resolve(entry.file());
	}

	/**
	 * Why nothing can be downloaded into the folder, if so: it cannot be created or written to, or it is, holds or lies
	 * in a directory of the operator, whose tables are never the server's to move or delete. Creates the folder if
	 * need be.
	 */
	Optional<String> off() {
		try {
			// before anything is created: never a folder inside a directory of the operator
			Path planned = folder.toAbsolutePath().normalize();
			for (Path other : others) {
				Path operators = other.toAbsolutePath().normalize();
				if (planned.startsWith(operators) || operators.startsWith(planned)) {
					return Optional.of("the folder " + folder + " is or shares a directory of bestnode.tablebases.syzygy-paths ("
							+ other + "); give the downloads a folder of their own");
				}
			}
			Files.createDirectories(folder);
			if (!Files.isDirectory(folder) || !Files.isWritable(folder)) {
				return Optional.of("the folder " + folder + " is not writable");
			}
			Path real = folder.toRealPath();
			for (Path other : others) {
				if (!Files.isDirectory(other)) {
					continue;
				}
				Path operators = other.toRealPath();
				if (real.startsWith(operators) || operators.startsWith(real)) {
					return Optional.of("the folder " + folder + " is or shares a directory of bestnode.tablebases.syzygy-paths ("
							+ other + "); give the downloads a folder of their own");
				}
			}
			return Optional.empty();
		}
		catch (IOException | SecurityException e) {
			return Optional.of("the folder " + folder + " is not writable");
		}
	}

	/** The free bytes of the folder's disk, -1 if they cannot be told. */
	long free() {
		try {
			FileStore store = Files.getFileStore(folder);
			return store.getUsableSpace();
		}
		catch (IOException e) {
			return -1;
		}
	}

	/** Where a table of the list is, by its size alone: in the folder, in a directory of the operator, or nowhere. */
	Place place(SyzygyFiles.Entry entry) {
		if (size(folder.resolve(entry.file())) == entry.size()) {
			return Place.DOWNLOADED;
		}
		for (Path other : others) {
			if (size(other.resolve(entry.file())) == entry.size()) {
				return Place.OTHER;
			}
		}
		return Place.MISSING;
	}

	/** The bytes a target still needs: its missing files, less what is already in their partial files. */
	long remaining(int target) {
		long bytes = 0;
		for (SyzygyFiles.Entry entry : files.upTo(target)) {
			if (place(entry) == Place.MISSING) {
				long begun = size(partial(entry));
				bytes += entry.size() - Math.clamp(begun, 0, entry.size());
			}
		}
		return bytes;
	}

	/**
	 * Whether the table is there and may be used: in a directory of the operator with the right size, or in the folder
	 * with the right size and a SHA-256 that was checked, now if it was not before. A file in the folder that is not
	 * the table is deleted.
	 */
	boolean present(SyzygyFiles.Entry entry) throws IOException {
		Path file = folder.resolve(entry.file());
		long size = size(file);
		if (size >= 0) {
			if (size == entry.size() && (verified().contains(entry.table()) || sha256(file).equals(entry.sha256()))) {
				markVerified(entry);
				return true;
			}
			LOG.warn("Syzygy table {} in the download folder is not the table of the list and is deleted", file);
			Files.deleteIfExists(file);
		}
		return place(entry) == Place.OTHER;
	}

	/** Whether the file in the folder needs its checksum computed before it counts: there, right size, not checked. */
	boolean unchecked(SyzygyFiles.Entry entry) {
		return size(folder.resolve(entry.file())) == entry.size() && !verified().contains(entry.table());
	}

	/** How much of the table is in its partial file; one that is larger than the table is deleted. */
	long begun(SyzygyFiles.Entry entry) throws IOException {
		Path partial = partial(entry);
		Files.createDirectories(partial.getParent());
		long size = size(partial);
		if (size > entry.size()) {
			Files.delete(partial);
			return 0;
		}
		return Math.max(size, 0);
	}

	/**
	 * Checks the finished partial file against the list and moves it into the folder; a file that does not match is
	 * deleted and never used.
	 */
	void accept(SyzygyFiles.Entry entry) throws IOException {
		Path partial = partial(entry);
		long size = size(partial);
		if (size != entry.size() || !sha256(partial).equals(entry.sha256())) {
			Files.deleteIfExists(partial);
			throw new TablebaseDownloadException(TablebaseDownloadException.Kind.CONTENT,
					size != entry.size() ? entry.file() + " has " + size + " bytes instead of " + entry.size()
							: entry.file() + " does not match its SHA-256; nothing was kept");
		}
		Files.move(partial, folder.resolve(entry.file()), StandardCopyOption.ATOMIC_MOVE,
				StandardCopyOption.REPLACE_EXISTING);
		markVerified(entry);
	}

	/**
	 * Takes the downloaded tables above the target out of the folder, into {@code .removed/}, so that the next listing
	 * no longer has them, and deletes what was begun of them. Returns how many were taken out.
	 */
	int setAside(int target) throws IOException {
		int moved = 0;
		Set<String> verified = verified();
		for (SyzygyFiles.Entry entry : files.entries()) {
			if (entry.level() <= target) {
				continue;
			}
			Files.deleteIfExists(partial(entry));
			Path file = folder.resolve(entry.file());
			if (Files.exists(file)) {
				Path removed = folder.resolve(REMOVED);
				Files.createDirectories(removed);
				Files.move(file, removed.resolve(entry.file()), StandardCopyOption.ATOMIC_MOVE,
						StandardCopyOption.REPLACE_EXISTING);
				verified.remove(entry.table());
				moved++;
			}
		}
		if (moved > 0) {
			writeVerified(verified);
		}
		return moved;
	}

	/** Notes that an admin lowered the target: the tables above it are to be set aside and deleted. */
	void markRemoval() throws IOException {
		Files.createDirectories(folder.resolve(REMOVED));
	}

	/** Whether a removal was asked for, or tables were set aside and wait to be deleted. */
	boolean hasRemoved() {
		return Files.isDirectory(folder.resolve(REMOVED));
	}

	/** Deletes what was set aside. */
	void deleteRemoved() throws IOException {
		Path removed = folder.resolve(REMOVED);
		if (!Files.isDirectory(removed)) {
			return;
		}
		try (Stream<Path> entries = Files.list(removed)) {
			for (Path file : entries.toList()) {
				Files.deleteIfExists(file);
			}
		}
		Files.deleteIfExists(removed);
	}

	/** Forgets which tables were checked, so that each is checked again (the card's "Check files"). */
	void forgetVerified() throws IOException {
		Files.deleteIfExists(folder.resolve(VERIFIED));
	}

	/** Whether the tables were checked against another list than the one this release ships, or never. */
	boolean checkedAgainstAnotherList() {
		try {
			Path file = folder.resolve(VERIFIED);
			return Files.exists(file) && !Files.readAllLines(file, StandardCharsets.UTF_8).contains(listMark);
		}
		catch (IOException | UncheckedIOException e) {
			return true;
		}
	}

	private Set<String> verified() {
		Path file = folder.resolve(VERIFIED);
		try {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			// names checked against an older list count for nothing: a release may ship a corrected list
			return lines.contains(listMark) ? new HashSet<>(lines) : new HashSet<>();
		}
		catch (NoSuchFileException e) {
			return new HashSet<>();
		}
		catch (IOException e) {
			LOG.warn("{} cannot be read, the tables are checked again: {}", file, e.getMessage());
			return new HashSet<>();
		}
	}

	private void markVerified(SyzygyFiles.Entry entry) throws IOException {
		Set<String> verified = verified();
		if (verified.isEmpty()) {
			verified.add(entry.table());
			writeVerified(verified);
		}
		else if (verified.add(entry.table())) {
			Files.writeString(folder.resolve(VERIFIED), entry.table() + "\n", StandardCharsets.UTF_8,
					StandardOpenOption.APPEND);
		}
	}

	private void writeVerified(Set<String> verified) throws IOException {
		List<String> lines = new ArrayList<>();
		lines.add(listMark);
		verified.stream().filter(name -> !name.startsWith("#")).sorted().forEach(lines::add);
		Files.write(folder.resolve(VERIFIED), lines, StandardCharsets.UTF_8);
	}

	private static long size(Path file) {
		try {
			return Files.isRegularFile(file) ? Files.size(file) : -1;
		}
		catch (IOException e) {
			return -1;
		}
	}

	static String sha256(Path file) throws IOException {
		MessageDigest digest = sha256();
		byte[] buffer = new byte[1 << 16];
		try (InputStream in = Files.newInputStream(file)) {
			for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
				digest.update(buffer, 0, read);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("this Java has no SHA-256", e);
		}
	}

	/** Where a table is. */
	enum Place {

		DOWNLOADED, OTHER, MISSING

	}
}
