package ch.fahsel.bestnode.server.update;

import java.net.URI;
import java.time.Instant;
import java.util.List;

/**
 * The server's own version and its releases, as the site settings' Update card shows them to admins (F28).
 *
 * @param version the running version
 * @param selfUpdate whether the server updates itself (launcher and app folder)
 * @param selfUpdateNote where it installs, or why it does not
 * @param mode {@code scheduled} or {@code early-access}
 * @param checking why the server does not check for releases, {@code null} when it does
 * @param lastCheck when it last checked
 * @param latest the newest release when newer than this one, else {@code null}
 * @param notes that release's notes
 * @param failure what went wrong in the last check or download, {@code null} when nothing did
 * @param prepared the versions downloaded and verified in the app folder, newest first
 * @param preparing the version being downloaded, or {@code null}
 * @param skipped the versions early access leaves out
 * @param broken a version newer than this one that the launcher undid, with its reason, or {@code null}
 */
public record ReleaseView(String version, boolean selfUpdate, String selfUpdateNote, String mode, String checking,
		Instant lastCheck, String latest, URI notes, String failure, List<String> prepared, String preparing,
		List<String> skipped, Broken broken) {

	ReleaseView checked(Instant when, String newest, URI releaseNotes) {
		return new ReleaseView(version, selfUpdate, selfUpdateNote, mode, checking, when, newest, releaseNotes, null,
				prepared, preparing, skipped, broken);
	}

	ReleaseView failed(String why) {
		return new ReleaseView(version, selfUpdate, selfUpdateNote, mode, checking, lastCheck, latest, notes, why,
				prepared, preparing, skipped, broken);
	}

	ReleaseView preparing(String what) {
		return new ReleaseView(version, selfUpdate, selfUpdateNote, mode, checking, lastCheck, latest, notes, failure,
				prepared, what, skipped, broken);
	}

	ReleaseView folders(List<String> verified, List<String> left, Broken undone) {
		return new ReleaseView(version, selfUpdate, selfUpdateNote, mode, checking, lastCheck, latest, notes, failure,
				verified, preparing, left, undone);
	}

	/** A version the launcher undid, and why. */
	public record Broken(String version, String reason) {
	}
}
