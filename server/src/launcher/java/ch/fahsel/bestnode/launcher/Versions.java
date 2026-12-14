package ch.fahsel.bestnode.launcher;

/**
 * Compares release versions such as {@code 0.9.0} and {@code 0.10.1} part by part as numbers; a version with a
 * suffix ({@code 0.9.0-rc.1}) comes before the same version without it, and suffixes compare as in SemVer. The server's self-update has the same rule.
 */
final class Versions {

	private Versions() {
	}

	static int compare(String left, String right) {
		String[] a = core(left).split("\\.");
		String[] b = core(right).split("\\.");
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			long x = i < a.length ? number(a[i]) : 0;
			long y = i < b.length ? number(b[i]) : 0;
			if (x != y) {
				return Long.compare(x, y);
			}
		}
		String suffixA = left.contains("-") ? left.substring(left.indexOf('-') + 1) : "";
		String suffixB = right.contains("-") ? right.substring(right.indexOf('-') + 1) : "";
		if (suffixA.isEmpty() || suffixB.isEmpty()) {
			return Boolean.compare(suffixA.isEmpty(), suffixB.isEmpty());
		}
		// pre-release suffixes as SemVer compares them: dot by dot, numbers as numbers and before words
		String[] a2 = suffixA.split("\\.");
		String[] b2 = suffixB.split("\\.");
		for (int i = 0; i < Math.min(a2.length, b2.length); i++) {
			boolean numberA = a2[i].matches("[0-9]{1,9}");
			boolean numberB = b2[i].matches("[0-9]{1,9}");
			int order = numberA && numberB ? Integer.compare(Integer.parseInt(a2[i]), Integer.parseInt(b2[i]))
					: numberA != numberB ? (numberA ? -1 : 1) : a2[i].compareTo(b2[i]);
			if (order != 0) {
				return order;
			}
		}
		return Integer.compare(a2.length, b2.length);
	}

	private static String core(String version) {
		int dash = version.indexOf('-');
		return dash < 0 ? version : version.substring(0, dash);
	}

	private static long number(String part) {
		try {
			return Long.parseLong(part);
		}
		catch (NumberFormatException ex) {
			return -1;
		}
	}
}
