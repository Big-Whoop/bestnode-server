package ch.fahsel.bestnode.server.update;

import java.util.regex.Pattern;

/** Release versions {@code MAJOR.MINOR.PATCH}, with an optional pre-release suffix after {@code -} (F28). */
final class Versions {

	private static final Pattern VERSION = Pattern.compile("[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}(-[0-9A-Za-z.]{1,30})?");

	private Versions() {
	}

	static boolean valid(String version) {
		return version != null && VERSION.matcher(version).matches();
	}

	/**
	 * Compares two versions: by their numbers, and a pre-release before the release of the same numbers; anything
	 * that is no version counts as {@code 0.0.0}.
	 */
	static int compare(String left, String right) {
		int[] a = numbers(left);
		int[] b = numbers(right);
		for (int i = 0; i < 3; i++) {
			if (a[i] != b[i]) {
				return Integer.compare(a[i], b[i]);
			}
		}
		String suffixA = suffix(left);
		String suffixB = suffix(right);
		if (suffixA.isEmpty() || suffixB.isEmpty()) {
			return Boolean.compare(suffixA.isEmpty(), suffixB.isEmpty());
		}
		return compareSuffixes(suffixA, suffixB);
	}

	/** Pre-release suffixes as SemVer compares them: dot by dot, numbers as numbers and before words. */
	static int compareSuffixes(String left, String right) {
		String[] a = left.split("\\.");
		String[] b = right.split("\\.");
		for (int i = 0; i < Math.min(a.length, b.length); i++) {
			boolean numberA = a[i].matches("[0-9]{1,9}");
			boolean numberB = b[i].matches("[0-9]{1,9}");
			int order = numberA && numberB ? Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]))
					: numberA != numberB ? (numberA ? -1 : 1) : a[i].compareTo(b[i]);
			if (order != 0) {
				return order;
			}
		}
		return Integer.compare(a.length, b.length);
	}

	private static int[] numbers(String version) {
		int[] numbers = new int[3];
		if (version == null) {
			return numbers;
		}
		String[] parts = version.split("[-+]", 2)[0].split("\\.");
		for (int i = 0; i < Math.min(3, parts.length); i++) {
			try {
				numbers[i] = Integer.parseInt(parts[i]);
			}
			catch (NumberFormatException ex) {
				numbers[i] = 0;
			}
		}
		return numbers;
	}

	private static String suffix(String version) {
		if (version == null) {
			return "";
		}
		int at = version.indexOf('-');
		return at < 0 ? "" : version.substring(at + 1);
	}
}
