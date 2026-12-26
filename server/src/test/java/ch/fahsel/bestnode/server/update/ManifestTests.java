package ch.fahsel.bestnode.server.update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A server release's signed manifest (F28, ADR 0047): verified with BestNode's key, only with {@code product:
 * "server"}; the release list keeps releases and pre-releases with a manifest.
 */
class ManifestTests {

	static final String MANIFEST = """
			{"product": "server", "version": "0.11.0", "published": "2026-12-20T10:00:00Z", "runtime": 25,
			 "protocol": "0.15", "client": "0.10.0",
			 "jar": {"url": "https://github.com/Big-Whoop/bestnode-server/releases/download/v0.11.0/bestnode-server-0.11.0.jar",
			         "sha256": "%s", "size": 61234567},
			 "notes": "https://github.com/Big-Whoop/bestnode-server/releases/tag/v0.11.0"}
			""".formatted("a".repeat(64));

	@Test
	void verifiesAServerManifestWithTheKey() {
		Manifest manifest = Manifest.verified(TestKeys.signed(MANIFEST, TestKeys.KEY),
				Manifest.keys(TestKeys.publicPem(TestKeys.KEY)));
		assertThat(manifest.version()).isEqualTo("0.11.0");
		assertThat(manifest.client()).isEqualTo("0.10.0");
		assertThat(manifest.minimumProtocol()).as("releases before F53 do not name it").isNull();
		assertThat(manifest.runtime()).isEqualTo(25);
		assertThat(manifest.jar().size()).isEqualTo(61234567);
	}

	@Test
	void namesTheOldestProtocolTheReleaseAccepts() {
		var key = Manifest.keys(TestKeys.publicPem(TestKeys.KEY));
		String with = MANIFEST.replace("\"client\"", "\"minimumProtocol\": \"0.14\", \"client\"");
		assertThat(Manifest.verified(TestKeys.signed(with, TestKeys.KEY), key).minimumProtocol()).isEqualTo("0.14");
		assertThatThrownBy(() -> Manifest.verified(TestKeys.signed(with.replace("0.14", "latest"), TestKeys.KEY), key))
			.isInstanceOf(ReleaseException.class)
			.hasMessageContaining("minimumProtocol");
	}

	@Test
	void refusesAnotherKeyAClientManifestAndAChangedField() {
		var key = Manifest.keys(TestKeys.publicPem(TestKeys.KEY));
		assertThatThrownBy(() -> Manifest.verified(TestKeys.signed(MANIFEST, TestKeys.OTHER), key))
			.isInstanceOf(ReleaseException.class)
			.hasMessageContaining("does not verify");
		assertThatThrownBy(() -> Manifest.verified(TestKeys.signed(MANIFEST.replace("\"server\"", "\"client\""),
				TestKeys.KEY), key)).hasMessageContaining("not a server's");
		assertThatThrownBy(() -> Manifest.verified(TestKeys.signed(MANIFEST.replace("\"product\": \"server\",", ""),
				TestKeys.KEY), key)).hasMessageContaining("not a server's");
		String tampered = new String(TestKeys.signed(MANIFEST, TestKeys.KEY), StandardCharsets.UTF_8)
			.replace("61234567", "61234568");
		assertThatThrownBy(() -> Manifest.verified(tampered.getBytes(StandardCharsets.UTF_8), key))
			.hasMessageContaining("does not verify");
	}

	@Test
	void theDefaultKeysAreBestNodes() {
		assertThat(Manifest.keys(ReleaseProperties.BESTNODE_KEYS)).hasSize(2)
			.allSatisfy(key -> assertThat(key.getAlgorithm()).isIn("Ed25519", "EdDSA"));
	}

	@Test
	void countsWhenEitherOfTwoKeysSigned() {
		var keys = Manifest.keys(TestKeys.publicPem(TestKeys.KEY) + "," + TestKeys.publicPem(TestKeys.OTHER));
		assertThat(Manifest.verified(TestKeys.signed(MANIFEST, TestKeys.KEY), keys).version()).isEqualTo("0.11.0");
		assertThat(Manifest.verified(TestKeys.signed(MANIFEST, TestKeys.OTHER), keys).version()).isEqualTo("0.11.0");
	}

	@Test
	void listsReleasesAndPreReleasesWithAManifest() {
		var list = Releases.releases("""
				[{"tag_name": "v0.12.0-rc1", "prerelease": true, "draft": false,
				  "assets": [{"name": "update.json", "browser_download_url": "https://github.com/x/v0.12.0-rc1/update.json"}]},
				 {"tag_name": "v0.11.0", "prerelease": false,
				  "assets": [{"name": "bestnode-server-0.11.0.jar", "browser_download_url": "https://github.com/x/a.jar"},
				             {"name": "update.json", "browser_download_url": "https://github.com/x/v0.11.0/update.json"}]},
				 {"tag_name": "v0.10.5", "assets": []},
				 {"tag_name": "nightly", "assets": [{"name": "update.json", "browser_download_url": "https://x"}]}]
				""".getBytes(StandardCharsets.UTF_8));
		assertThat(list).extracting(Releases.Release::version).containsExactly("0.12.0-rc1", "0.11.0");
		assertThat(list.getFirst().prerelease()).isTrue();
	}

	@Test
	void comparesVersionsWithPreReleasesBeforeTheirRelease() {
		assertThat(Versions.compare("0.10.0", "0.9.1")).isPositive();
		assertThat(Versions.compare("0.12.0-rc1", "0.12.0")).isNegative();
		assertThat(Versions.compare("0.12.0-rc2", "0.12.0-rc1")).isPositive();
		assertThat(Versions.compare("0.12.0-rc.10", "0.12.0-rc.9")).isPositive();
		assertThat(Versions.compare("0.12.0-1", "0.12.0-alpha")).isNegative();
		assertThat(Versions.compare("0.12.0-rc1", "0.11.0")).isPositive();
		assertThat(Versions.valid("0.10.0-SNAPSHOT")).isTrue();
		assertThat(Versions.valid("../x")).isFalse();
		assertThat(List.of("0.9.0", "0.10.0").stream().max(Versions::compare)).contains("0.10.0");
	}
}
