package ch.fahsel.bestnode.server.update;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The server's launcher (F28, ADR 0047), as the server sees it: whether it started this server, which version it
 * started, its app folder, and its switch. The launcher is on the system class path and this server in a class loader
 * of its own, so the switch is called through reflection.
 */
@Component
class LauncherBridge {

	static final String LAUNCHER = "ch.fahsel.bestnode.launcher.Launcher";

	static final String VERSION_PROPERTY = "bestnode.launcher.version";

	static final String FOLDER_PROPERTY = "bestnode.launcher.folder";

	static final String INSTALLED_PROPERTY = "bestnode.launcher.installed";

	static final String BUNDLED = "bundled";

	/** Whether the launcher started this server, so that it can switch versions. */
	boolean present() {
		return System.getProperty(VERSION_PROPERTY) != null;
	}

	/** The version folder the launcher started, empty for the release's own jar or without the launcher. */
	Optional<String> startedVersion() {
		String version = System.getProperty(VERSION_PROPERTY);
		return version == null || BUNDLED.equals(version) ? Optional.empty() : Optional.of(version);
	}

	/** The version of the release's own jar, the one of the image or the installation; empty without the launcher. */
	Optional<String> installedVersion() {
		return Optional.ofNullable(System.getProperty(INSTALLED_PROPERTY));
	}

	/** The launcher's app folder, empty without the launcher or without a folder. */
	Optional<Path> folder() {
		return Optional.ofNullable(System.getProperty(FOLDER_PROPERTY)).map(Path::of);
	}

	/**
	 * Asks the launcher to switch to the version named in the app folder; it runs {@code close} on its own thread
	 * first.
	 *
	 * @throws ReleaseException when no launcher started this server
	 */
	void switchVersion(Runnable close) {
		if (!present()) {
			throw new ReleaseException("this server was not started by its launcher and cannot switch versions");
		}
		try {
			ClassLoader.getSystemClassLoader()
				.loadClass(LAUNCHER)
				.getMethod("switchVersion", Runnable.class)
				.invoke(null, close);
		}
		catch (InvocationTargetException ex) {
			throw new ReleaseException("the launcher refused the switch: " + ex.getCause(), ex.getCause());
		}
		catch (ReflectiveOperationException ex) {
			throw new ReleaseException("the launcher cannot be reached: " + ex, ex);
		}
	}
}
