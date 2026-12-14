/**
 * The server's self-update (F28, ADR 0047): its releases' signed manifests, checking for them, downloading and
 * verifying a version into the app folder, early access, and handing over to the launcher at the update an admin
 * scheduled (F27). The launcher itself is a program of its own, outside this application and its rules.
 */
package ch.fahsel.bestnode.server.update;
