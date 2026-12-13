package ch.fahsel.bestnode.server.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;

/**
 * Random secrets of 256 bits and their SHA-256: sessions, mail links, client tokens and device codes are stored only
 * as the hash, which is enough for random secrets and allows an indexed lookup (F05).
 */
public final class Secrets {

	private static final SecureRandom RANDOM = new SecureRandom();

	/** Letters of user codes, without look-alikes (RFC 8628, section 6.1). */
	private static final String USER_CODE_LETTERS = "BCDFGHJKLMNPQRSTVWXZ";

	private Secrets() {
	}

	/** 32 random bytes in Base64url without padding. */
	public static String random() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** Upper-case, lower-case, digits and other characters of initial passwords, without look-alikes. */
	private static final String[] PASSWORD_CLASSES = { "ABCDEFGHJKLMNPQRSTUVWXYZ", "abcdefghijkmnopqrstuvwxyz",
			"23456789", "-_.+=!?#%" };

	/**
	 * The initial admin's password (F13): 24 random characters with at least one of each class, so that it meets the
	 * password rules.
	 */
	static String initialPassword() {
		var characters = new ArrayList<Character>();
		for (String characterClass : PASSWORD_CLASSES) {
			characters.add(characterClass.charAt(RANDOM.nextInt(characterClass.length())));
		}
		String all = String.join("", PASSWORD_CLASSES);
		while (characters.size() < 24) {
			characters.add(all.charAt(RANDOM.nextInt(all.length())));
		}
		Collections.shuffle(characters, RANDOM);
		var password = new StringBuilder();
		characters.forEach(password::append);
		return password.toString();
	}

	/** A client token: {@code bn_} and 32 random bytes, so that secret scanners recognize it. */
	static String clientToken() {
		return "bn_" + random();
	}

	/** A user code of 8 letters, shown as {@code ABCD-EFGH}. */
	static String userCode() {
		var code = new StringBuilder();
		for (int i = 0; i < 8; i++) {
			if (i == 4) {
				code.append('-');
			}
			code.append(USER_CODE_LETTERS.charAt(RANDOM.nextInt(USER_CODE_LETTERS.length())));
		}
		return code.toString();
	}

	/** The SHA-256 of a secret, in hex. */
	public static String hash(String secret) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is missing from the JDK", e);
		}
	}
}
