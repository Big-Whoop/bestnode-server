package ch.fahsel.bestnode.server.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The server's own texts by key (F48): the files, the choice of language, placeholders and the keys the code uses. */
class MessagesTests {

	private static final Pattern KEY = Pattern.compile("\"((?:server|mail)\\.[A-Za-z0-9.]*[A-Za-z0-9])\"");

	private static final Pattern MAIL = Pattern.compile("mailer\\.send\\([^;]*?\"([a-zA-Z]+)\"|mail\\(user, (?:[a-z]+, )?\"([a-zA-Z]+)\"|closeAccount\\([^;]*\"([a-zA-Z]+)\"\\)");

	@Test
	void theLanguagesAreTheFilesThatExist() {
		assertThat(Messages.BUNDLED.languages()).contains("en", "de");
		assertThat(Messages.BUNDLED.has("fr")).isFalse();
	}

	@Test
	void aNewFileIsANewLanguageWithNothingElseChanged() {
		var messages = new Messages(Map.of("en", Map.of("server.x", "hello {name}"), "xx", Map.of("server.x", "salü {name}")));

		assertThat(messages.languages()).containsExactly("en", "xx");
		assertThat(messages.choose(null, List.of(Locale.forLanguageTag("xx-CH"), Locale.ENGLISH))).isEqualTo("xx");
		assertThat(messages.text("xx", "server.x", Map.of("name", "Peter"))).isEqualTo("salü Peter");
	}

	@Test
	void theSettingComesFirstThenTheRequestThenEnglish() {
		List<Locale> german = List.of(Locale.forLanguageTag("de-CH"), Locale.ENGLISH);

		assertThat(Messages.BUNDLED.choose("en", german)).isEqualTo("en");
		assertThat(Messages.BUNDLED.choose(null, german)).isEqualTo("de");
		assertThat(Messages.BUNDLED.choose("fr", List.of(Locale.FRENCH))).isEqualTo("en");
		assertThat(Messages.BUNDLED.choose(null, List.of())).isEqualTo("en");
	}

	@Test
	void aKeyALanguageLacksFallsBackToEnglish() {
		var messages = new Messages(Map.of("en", Map.of("server.x", "hello", "server.y", "bye"), "xx", Map.of("server.x", "salü")));

		assertThat(messages.text("xx", "server.y", Map.of())).isEqualTo("bye");
		assertThatThrownBy(() -> messages.text("xx", "server.z", Map.of())).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void placeholdersAreFilledAndTextsInThemPutInTheSameLanguage() {
		Text lack = Text.of("server.capabilities.noPonder");
		Text refusal = Text.of("server.tournaments.engineLacks", "entrant", "a/pc/sf", "lack", lack);

		assertThat(refusal.english()).isEqualTo("a/pc/sf: the engine has no Ponder option");
		assertThat(refusal.in("de")).isEqualTo("a/pc/sf: " + lack.in("de"));
		assertThat(Text.of("server.tournaments.refusals", "refusals", List.of(refusal, Text.of("server.tournaments.notConnected",
				"client", "b/pc"))).english()).isEqualTo("a/pc/sf: the engine has no Ponder option; b/pc is not connected");
	}

	@Test
	void aTextIsOnlyBuiltFromAKeyOfTheFiles() {
		assertThatThrownBy(() -> Text.of("the tournament is unknown")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Text.of("server.x", "odd")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void everyKeyTheCodeNamesIsInEnglishWithASubjectAndABodyForEachMail() throws IOException {
		var named = new TreeSet<String>();
		var mails = new TreeSet<String>();
		try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
			for (Path file : files.filter(each -> each.toString().endsWith(".java")).toList()) {
				// the examples in comments are no keys
				String source = Files.readString(file).replaceAll("(?m)^\\s*\\*.*$", "");
				Matcher key = KEY.matcher(source);
				while (key.find()) {
					named.add(key.group(1));
				}
				Matcher mail = MAIL.matcher(source);
				while (mail.find()) {
					for (int group = 1; group <= mail.groupCount(); group++) {
						if (mail.group(group) != null) {
							mails.add(mail.group(group));
						}
					}
				}
			}
		}
		mails.forEach(mail -> {
			named.add("mail." + mail + ".subject");
			named.add("mail." + mail + ".body");
		});

		assertThat(named).hasSizeGreaterThan(200);
		assertThat(mails).contains("confirm", "reset", "known", "setUp", "blocked", "blockedWithNote", "unblocked",
				"deleted", "closed", "emailChanged");
		assertThat(named.stream().filter(key -> !Messages.BUNDLED.hasKey(key)).toList()).isEmpty();
	}
}
