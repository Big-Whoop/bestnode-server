# F29: Tray icon for the desktop client

- **Status:** draft
- **Repositories:** client (all of it), server (this spec only)
- **Doc:** https://claude.ai/artifact/F8Hn59qLq3fnFndAT5kQUp
- **Builds on:** F10 (client web UI), F25 (installers, start at login, quit, self-update), client PR 39 / client
  ADR 1007 (opening the browser through the XDG desktop portal on Linux).
- **Decision records:** client ADR 1008 (written with the build), see [Decisions](#decisions).

## Goal

Today the installed client has no window. It opens the web UI in the browser once at start, and when started at
login (F25) not even that. Once the browser tab is closed, nothing shows that BestNode runs, whether it plays, or how
to get back to it or end it, short of typing `localhost:8357` or using the task manager.

Afterwards the client shows the BestNode icon in the system tray (Windows), the panel's status area (Linux) and the
menu bar (macOS) for as long as it runs. Hovering shows what it does; a click opens the web UI; a small menu
connects, disconnects and quits it.

## Scope

In:

- A tray icon for the installed client on **Windows** (.msi), **Linux** (AppImage and the portable .tar.gz) and
  **macOS** (.dmg, menu bar), and for the plain jar started on a desktop.
- Its **tooltip** and a **menu** with status, open, connect or disconnect, an update when one is waiting, and quit.
- Showing the client's state in the tooltip and the menu's first line, live.
- A setting to switch the icon off.

Not in:

- System notifications (balloons, toasts) for finished games or lost connections: later, if wished (question 6).
- A window of its own: the web UI stays the only user interface.
- Settings, engines, tournaments in the menu: they stay in the web UI.
- GNOME without the AppIndicator extension shows no tray icons at all (see below); BestNode does not work around it.

## Behaviour

### Where the icon comes from

| System | How | Shown by |
|---|---|---|
| Windows 10/11 | Java's `java.awt.SystemTray` (Shell_NotifyIcon) | the notification area; Windows puts a new icon in the overflow (^) until the user drags it out or switches it on under *Taskbar settings* |
| macOS 12+ | Java's `java.awt.SystemTray` (an NSStatusItem) | the menu bar, right side |
| Linux | **StatusNotifierItem** over the session D-Bus (`org.kde.StatusNotifierItem` with a `com.canonical.dbusmenu` menu), through the D-Bus library of question 8, no AWT | KDE Plasma, Ubuntu's GNOME (AppIndicator extension, on by default), Cinnamon, MATE, Budgie, LXQt, XFCE (status notifier plugin), wlroots bars (Waybar and others); on X11 and Wayland |

Why not AWT on Linux: `java.awt.SystemTray` on Linux uses the old XEmbed tray protocol. It works only on X11, not on
Wayland, GNOME has dropped it, KDE shows it only through a compatibility proxy, and AWT on Linux needs the same
desktop libraries that the AppImage's runtime does not find on every distribution (the reason for client ADR 1007).
StatusNotifierItem is what current Linux desktops show, on X11 and Wayland, and it needs nothing but the session
D-Bus that the client already speaks for the browser.

Vanilla GNOME (Fedora Workstation, Debian's GNOME without the extension) shows no tray icons at all, from any program.
There the client runs exactly as today, and the docs name the AppIndicator extension.

**No icon possible** (no desktop, no session bus, no status notifier host, `SystemTray.isSupported()` false, or the
setting off): the client logs one INFO line ("No tray icon: …") and runs as today. A host that appears later (the
panel restarted, the extension switched on) is picked up: the client watches for the
`org.kde.StatusNotifierWatcher` name on the bus and registers again.

### The icon

- The BestNode favicon from `branding/` (the face, made for 16 to 48 px): `png/bestnode-favicon-16/32/48.png` and
  `png/bestnode-app-icon-64.png`, the system picks the size it needs (Windows scales by DPI, Linux gets them as
  `IconPixmap` in ARGB, macOS gets 16 and 32 px for Retina).
- One icon, no state colours, in v1 (question 4). The state is in the tooltip and in the menu.
- macOS: the full-colour favicon, not a monochrome "template" image (question 5).
- The images are copies of existing branding files; no colour is added (ADR 0036).

### Tooltip

One or two lines, updated live:

- `BestNode – offline`
- `BestNode – connecting to play.bestnode.org`
- `BestNode – connected to play.bestnode.org` and, when games run, `2 games running`
- `BestNode – connection lost, reconnecting` (F12)
- second line `Update 0.10.0 ready` when an update waits to be installed by hand (F25).

On Linux the tooltip is the item's `ToolTip` property, `Status` is `Active` as long as the client runs (some panels
hide `Passive` items behind an arrow; question 7), and the `Title` is `BestNode`.

### Click and menu

- **Left click** (Windows, Linux `Activate`): opens the web UI in the default browser, as the start does
  (`LocalMachine.browse`, with the portal fallback of ADR 1007). On the first run it opens the setup wizard.
- **Right click** (Windows, Linux), **click** (macOS, where the menu is the only action): the menu.

The menu (question 1):

```
  Connected to play.bestnode.org · 2 games      (greyed, status only)
  ─────────────────────────────
  Open BestNode                                  (bold on Windows: the default action)
  Disconnect                                     or: Connect to play.bestnode.org
  Install update 0.10.0                          (only when one waits)
  ─────────────────────────────
  Quit BestNode
```

- **Connect to *server*** connects to the server selected on the Servers tab, as its Connect button does. Hidden while
  no server is set up; then *Open BestNode* leads to the wizard.
- **Disconnect**: with no game running it disconnects at once. While games run it does not decide alone: it opens the
  web UI on the Servers tab with its dialog "Disconnect while games run?" (after the running games, or now;
  question 2).
- **Install update *x.y.z***: installs as the web UI's banner does; the client switches between games (F25).
- **Quit BestNode**: with no game running it quits at once, as *Quit client* in the web UI. While games run it opens
  the web UI with its dialog "Quit the client?", which says that the engines end now (question 2).
- The menu changes with the state (connected, connecting, offline, update waiting) while it is closed; on Linux the
  client sends `LayoutUpdated`, on Windows and macOS it replaces the AWT `PopupMenu` items.

### Start and the web UI

- At a normal start the client still opens the browser (F10). At a start at login (`--bestnode.ui.open-browser=false`,
  F25) the tray icon is the only sign that it runs, which is the point of this feature.
- The icon appears once the web UI answers, and disappears when the client closes (quit, the end of the JVM, or the
  switch to a new version by the update launcher, after which the new version shows its own icon).

### Setting

`bestnode.tray.enabled` (`TrayProperties`, default `true`). `false` shows no icon, for people who do not want one and
for headless machines where the client logs the reason anyway. Also on the General tab of the web UI as "Show the
BestNode icon in the tray / menu bar", saved like the other general settings and applied at once.

### macOS specifics

- The installer's launcher gets `-Dapple.awt.UIElement=true`: BestNode lives in the menu bar only, with no Dock icon and
  no app menu (like Dropbox or the Docker Desktop helper). Without it, the first AWT call would put a Java app in the
  Dock whose Quit ends the JVM without the client's shutdown (question 3).
- AWT is only touched on Windows and macOS; on Linux the client never loads AWT for the tray.

## Implementation notes

- **Package `tray`**: builds the menu and tooltip from the client's state (connection, games, update), a pure
  function of a state record, and maps the menu's clicks to the same services the web UI's API calls (connect,
  disconnect, quit, install update, browse). It subscribes nothing itself: its `Flux` of states and of clicks is one
  branch of a `Lifecycle`'s `start` (`Tray`, `SmartLifecycle`).
- **Backends** in `reactive`, the only place that hands off threads:
  - `AwtTray` (`@SchedulerWrapper`, client ADR 1008): adds, updates and removes the `TrayIcon` on the AWT event
    thread (`EventQueue.invokeLater`) and turns AWT's `ActionEvent`s into a `Flux` of clicks through a sink.
  - `StatusNotifier` (`@SchedulerWrapper`, client ADR 1008): exports `/StatusNotifierItem` and `/MenuBar` on the
    session bus, registers with `org.kde.StatusNotifierWatcher`, answers `Get`/`GetAll`/`GetLayout`/`Event`/
    `AboutToShow`, sends `NewToolTip`, `NewStatus` and `LayoutUpdated`, and watches `NameOwnerChanged` for the watcher.
- **D-Bus**: exporting objects needs variants, structs, arrays, properties and signals, beyond the method calls with
  string arguments that `DesktopPortal` does. ADR 1007 said that anything more belongs in a library: the build uses
  **dbus-java** 5.x (`dbus-java-core` and `dbus-java-transport-native-unixsocket`, MIT, pure Java over the JDK's Unix
  domain sockets, no native code; question 8) and moves `DesktopPortal` onto it, so that one D-Bus code remains.
  Its own receiving threads are the library's, like Netty's; what they hand in goes into sinks inside the wrapper.
- **Update launcher (client ADR 1005)**: AWT's classes live in the platform class loader and outlive a client
  version. The `Lifecycle`'s `stop` removes the `TrayIcon` and its listeners, and closes the D-Bus connection, before
  the launcher switches; otherwise the old version's classes would stay reachable and two icons would show.
- **jlink**: `java.desktop` is in the runtime already; dbus-java needs no further module.

## Acceptance criteria

1. On Windows 11 (installed .msi) the icon appears in the notification area (or its overflow) while the client runs;
   hover shows the tooltip of the current state; left click opens the web UI; right click shows the menu of
   *Behaviour*.
2. On Linux the AppImage shows the icon in KDE Plasma (Wayland) and in a second StatusNotifierItem host (Ubuntu's
   GNOME with the AppIndicator extension, or Waybar), with the same tooltip, click and menu, also on NixOS where AWT
   cannot load GTK.
3. On macOS the icon is in the menu bar, BestNode has no Dock icon, and a click shows the menu (checked on a GitHub
   macOS runner by screenshot, question 9).
4. The tooltip and the menu's first line follow the state within 2 s: offline → connecting → connected → games running
   → connection lost; *Install update* appears when an update waits and vanishes once installed.
5. *Connect* connects the selected server; *Disconnect* and *Quit* act at once without games and open the web UI's
   dialog while games run.
6. On a machine without a tray host (vanilla GNOME, no session bus, headless) the client starts, logs one INFO line and
   works as before; no exception, no WARN.
7. When a status notifier host appears after the start (panel restarted), the icon appears without restarting the
   client.
8. `bestnode.tray.enabled=false` and the General tab switch show no icon; switching it on again shows it at once.
9. After a self-update switch (F25) exactly one icon shows, the new version's, and the old version's class loader is
   released (`LauncherTests`-style test with a tray stand-in).
10. `TrayMenuTests` cover the menu and tooltip for every state; `StatusNotifierTests` run against a real `dbus-daemon`
    with a fake `StatusNotifierWatcher` and host: registration, `GetLayout`, `Event` "clicked" for each item,
    `LayoutUpdated` and `NewToolTip` on a state change, re-registration when the watcher restarts.
11. The client's ArchUnit rules hold unchanged apart from the two new `@SchedulerWrapper` classes recorded in client
    ADR 1008; no process is started.
12. The user docs (client README, installing section) describe the icon, its menu, the Windows overflow and the GNOME
    extension.

## Decisions

- Windows and macOS through AWT `SystemTray`, Linux through StatusNotifierItem over D-Bus; AWT is not used on Linux.
- dbus-java as the D-Bus library, replacing the hand-written `DesktopPortal` code (recommended, question 8).
- Two new scheduler wrappers, `AwtTray` and `StatusNotifier`: client ADR 1008, which also supersedes the last
  consequence of ADR 1007 ("anything more belongs in a library and a new decision").
- macOS: menu bar only, no Dock icon (question 3).
- No new colour and no new drawing: the favicon PNGs as they are.

## Answers

Peter, 2026-12-14: questions 1 to 8 as recommended. Question 9: GitHub's Windows and macOS runners only as long as
they cost nothing. Standard runners are free for public repositories; until F08 the private repositories use the
account's included Actions allowance ($12 a month on GitHub Free, macOS at $0.062 a minute, about 190 macOS minutes),
and the tray check adds only a few minutes to each release run that uses them already. Usage beyond the allowance is
blocked, not billed, as long as no payment method is on file; if one is, an Actions budget of $0 keeps it so.

<details><summary>The questions as asked</summary>

1. **Menu items.** Recommendation: status line, *Open BestNode*, *Connect* / *Disconnect*, *Install update* (only when
   one waits), *Quit BestNode*, as above. Not in v1: *Start at login* as a checkbox, pausing auto-join, a list of
   running games with links. They are easy to add later; a short menu stays readable.
2. **Disconnect and Quit while games run.** Recommendation: the tray does not decide; it opens the web UI's existing
   dialog (for Disconnect: after the running games or now; for Quit: quit now or cancel). A tray menu cannot show
   that choice well, and a stray click must not cost running games. Alternative: items of their own such as
   *Disconnect after the games*. A *Quit after the games* would be new behaviour (the web UI has none) and is left
   out.
3. **macOS: menu bar only, no Dock icon?** Recommendation: yes (`apple.awt.UIElement`). A background helper with a menu
   bar icon is what Mac users expect from such a program, and a Java Dock icon would bring its own Quit that bypasses
   the client's shutdown. You do not need a Mac for this; it is checked on GitHub's macOS runner.
4. **Show the state in the icon itself?** Recommendation: not in v1. At 16 px a coloured dot is hard to see, and it
   would need a decision about palette colours on backgrounds the client does not know (light and dark taskbars). The
   tooltip and the menu say it in words. If wished later, a red dot for "needs attention" with the existing `red-53`.
5. **macOS monochrome icon?** macOS draws most menu bar icons as black-and-transparent "template" images that it
   recolours for light and dark menu bars. That needs a new silhouette drawing of the face. Recommendation: the
   full-colour favicon in v1 (allowed, and many apps do it); a template drawing only if it looks out of place, asked
   then as its own question because of the palette rule.
6. **Notifications** ("connection lost", "tournament finished") through the tray? Recommendation: not in v1; the
   icon first, notifications as their own small feature if wished.
7. **Linux: Status `Active` only while games run?** Some panels (KDE) fold passive items behind an arrow.
   Recommendation: `Active` always while the client runs: a newcomer should see it. Alternative: `Passive` when idle.
8. **dbus-java instead of more hand-written D-Bus code?** Recommendation: yes. A status notifier needs properties,
   variants, signals and an exported menu; dbus-java is MIT, pure Java, maintained (5.2.2, 2026), and `DesktopPortal`
   moves onto it so that only one D-Bus code remains. Alternative: extend `DesktopPortal` by hand (about 600 more
   lines, no dependency).

</details>

## Open questions

9. **Who checks Windows and macOS?** Recommendation: the release workflow, which already builds the .msi and the .dmg
   on GitHub-hosted Windows and macOS runners (`windows-latest`, `macos-latest`, `macos-15-intel`, F25), starts the
   packaged client there and takes a screenshot of the tray / menu bar for `verification.md`. Linux is checked on
   Peter's desktop with the AppImage (which desktop: KDE, GNOME, Hyprland/Sway?), and Windows by hand if a Windows
   machine is at hand.
