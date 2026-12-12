package ch.fahsel.bestnode.server.tournament;

/**
 * A known client: configured with a token, or signed in by name while it is connected or entered.
 *
 * @param name its name
 * @param signIn {@code token} or {@code name}
 * @param connected whether it is connected
 * @param engine its engine's name in its configuration, or {@code null} before it reported one
 * @param engineIdName the engine's {@code id name}, or {@code null}
 * @param multiPvMax the largest {@code MultiPV} the engine offers, or {@code null} without the option
 * @param ponder whether the engine has the {@code Ponder} option
 */
public record ClientView(String name, String signIn, boolean connected, String engine, String engineIdName,
		Long multiPvMax, boolean ponder) {
}
