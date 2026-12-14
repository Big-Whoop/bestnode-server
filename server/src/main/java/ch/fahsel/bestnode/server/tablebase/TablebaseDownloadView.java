package ch.fahsel.bestnode.server.tablebase;

import java.time.Instant;
import java.util.List;

/**
 * The tables and their download for the admin's card (F32).
 *
 * @param available the pieces the server's tables are complete up to and used with, 0 for none
 * @param folder the download folder, {@code null} when none is configured
 * @param writable whether downloads are on: a folder that can be written to
 * @param off why downloads are off, else {@code null}
 * @param freeBytes the free bytes of the folder's disk, {@code null} if unknown
 * @param minFreeBytes what must stay free after a download
 * @param target the level asked for: 0, 5 or 6
 * @param state {@code idle}, {@code downloading}, {@code paused}, {@code failed} or {@code done}
 * @param error why the download failed
 * @param changedAt when the state last changed
 * @param levels the levels 5 and 6 with what is there of them
 * @param current the file being downloaded or checked, {@code null} when none is
 * @param rate bytes per second over the last seconds
 */
public record TablebaseDownloadView(int available, String folder, boolean writable, String off, Long freeBytes,
		long minFreeBytes, int target, String state, String error, Instant changedAt, List<Level> levels,
		Current current, long rate) {

	/**
	 * @param level 5 for the tables of 3 to 5 pieces, 6 for those of 6 pieces
	 * @param files how many files it has
	 * @param bytes their size
	 * @param present how many are there, downloaded or in a directory of the operator
	 * @param presentBytes their size
	 * @param downloaded how many of those are in the download folder
	 * @param downloadedBytes their size
	 * @param active whether games use the level
	 */
	public record Level(int level, int files, long bytes, int present, long presentBytes, int downloaded,
			long downloadedBytes, boolean active) {
	}

	/**
	 * @param name the file, {@code KRPvKR.rtbw}
	 * @param bytes its size
	 * @param received how much of it is there
	 * @param checking whether its checksum is being computed rather than the file downloaded
	 */
	public record Current(String name, long bytes, long received, boolean checking) {
	}
}
