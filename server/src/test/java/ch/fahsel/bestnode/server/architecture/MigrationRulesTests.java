package ch.fahsel.bestnode.server.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Migrations only expand the schema (ADR 0047, F28 §5): an undone update runs the previous release on the newer
 * schema, so from the first migration after the self-update on, a migration drops, renames or adds a {@code not null}
 * without a default only when it names the release that stopped using what it changes ({@code -- contract: 0.11.0}).
 */
class MigrationRulesTests {

	/** The first migration the rule holds for: the ones before it were written before the server updated itself. */
	private static final int FIRST = 20;

	private static final Pattern VERSION = Pattern.compile("V(\\d+)__.*\\.sql");

	private static final Pattern CONTRACT = Pattern.compile("--\\s*contract:\\s*\\d+\\.\\d+\\.\\d+");

	private static final Pattern COMMENT = Pattern.compile("--[^\\n]*");

	private static final Pattern DROP_OR_RENAME = Pattern.compile("\\b(drop|rename)\\b");

	@Test
	void migrationsOnlyExpandTheSchemaUnlessTheyNameTheReleaseThatStoppedUsingIt() throws IOException {
		List<String> broken = new ArrayList<>();
		for (Resource migration : new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql")) {
			Matcher version = VERSION.matcher(migration.getFilename());
			if (version.matches() && Integer.parseInt(version.group(1)) >= FIRST) {
				String sql = migration.getContentAsString(StandardCharsets.UTF_8);
				contracts(sql).forEach(reason -> broken.add(migration.getFilename() + ": " + reason));
			}
		}
		assertThat(broken).isEmpty();
	}

	@Test
	void theRuleFindsWhatContractsTheSchema() {
		assertThat(contracts("alter table pause add column note text;")).isEmpty();
		assertThat(contracts("alter table pause add column n int not null default 0;")).isEmpty();
		assertThat(contracts("-- we drop nothing\ncreate index pause_by on pause (by);")).isEmpty();
		assertThat(contracts("alter table pause drop column note;")).singleElement().asString().contains("drop");
		assertThat(contracts("ALTER TABLE pause RENAME COLUMN a TO b;")).singleElement().asString().contains("rename");
		assertThat(contracts("alter table pause add column n int not null;")).singleElement()
			.asString()
			.contains("not null");
		assertThat(contracts("-- contract: 0.11.0\nalter table pause drop column note;")).isEmpty();
	}

	/** Why the migration contracts the schema, nothing if it only expands it or names the release (the contract note). */
	static List<String> contracts(String sql) {
		if (CONTRACT.matcher(sql).find()) {
			return List.of();
		}
		List<String> reasons = new ArrayList<>();
		for (String statement : COMMENT.matcher(sql).replaceAll("").toLowerCase(Locale.ROOT).split(";")) {
			String trimmed = statement.strip().replaceAll("\\s+", " ");
			Matcher dropOrRename = DROP_OR_RENAME.matcher(trimmed);
			if (dropOrRename.find()) {
				reasons.add(dropOrRename.group(1) + " in \"" + trimmed + "\"");
			}
			else if (trimmed.startsWith("alter table") && trimmed.contains("not null") && !trimmed.contains("default")) {
				reasons.add("not null without a default in \"" + trimmed + "\"");
			}
		}
		return reasons;
	}
}
