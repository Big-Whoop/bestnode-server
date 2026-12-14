# F29: Verification

- **Pull requests:** client [bestnode-client#41](https://github.com/Big-Whoop/bestnode-client/pull/41) (tray icon,
  `DesktopPortal` on dbus-java, launcher, client ADR 1008) and this pull request. Both from branch
  `claude/project-thread-kgy7wn`. No protocol change, no palette change.
- **Built by:** Claude (the F29 spec thread).
- **Reviewed by:** a second Claude agent. Fixed after the review: Disconnect asks in the web UI whenever games run
  (also while reconnecting or disconnecting); the games count lives in the subscription, not in a field; an icon or
  D-Bus session opened after a cancel is removed instead of left behind; the launcher touches AWT first on Windows
  and macOS, so that AWT's app context does not keep a client version's class loader; `DesktopPortal` moved onto
  dbus-java (decision 8); menu items keep their D-Bus numbers; the status line reads "· 2 games".

## Acceptance criteria

| # | Criterion | Checked by | Result |
|---|---|---|---|
| 1 | Windows: icon, tooltip, left click opens, right click menu | CI job `tray` on `windows-latest` (Windows Server 2025, the Windows 11 shell) starts the client jar: "The BestNode icon is in the notification area", screenshot `verification/tray-windows.png` (the new icon is in the overflow behind the arrow, as the README says); left click → `Open BestNode` in `AwtTray` | icon pass; hover and clicks on a real desktop not automated, see notes |
| 2 | Linux AppImage on KDE and a second host, also on NixOS | `StatusNotifierTests` (dbus-java's embedded daemon, fake watcher and panel); once against a real `dbus-daemon` 1.14; end to end: the built jar on a real `dbus-daemon` with a fake panel registered, served `Offline / Open BestNode / Quit BestNode`, Open went to the portal, Quit ended the client. No AWT class is touched on Linux (the icon's PNGs are decoded in plain Java, `TrayImagesTests`) | protocol pass; KDE/GNOME/Waybar not run here, see notes |
| 3 | macOS: menu bar, no Dock icon, click shows the menu | CI job `tray` on `macos-latest` with `-Dapple.awt.UIElement=true`: "The BestNode icon is in the menu bar", screenshot `verification/tray-macos.png` (icon left of Spotlight, no Dock entry); the release adds the option to the app's launcher | pass (click not automated) |
| 4 | Tooltip and first line follow the state, Install update appears and goes | `TrayMenuTests` (every phase, games, update ready/installing), `StatusNotifierTests#announcesAChangedViewToThePanel` (`LayoutUpdated`, `NewToolTip`) | pass |
| 5 | Connect, Disconnect and Quit act at once without games, open the dialog with games | `Tray.act`: with games `#/servers?ask=disconnect` and `#/status?ask=quit` open the existing dialogs (`App.tsx`, `ServersPage.tsx`); without games `connections.disconnect(false)` and `Quit.ask`; end-to-end Quit from the menu | pass |
| 6 | No tray host, no bus, headless: one INFO line, no WARN | `StatusNotifierTests#waitsForAWatcherThatIsNotThereYet`, `#withoutASessionBusThereIsNoIcon`; `AwtTray` turns a missing tray into one INFO line; the end-to-end run logged no WARN or ERROR from the tray | pass |
| 7 | A host that appears later gets the icon | `StatusNotifierTests#registersAgainWhenTheWatcherComesBack`, `#waitsForAWatcherThatIsNotThereYet` | pass |
| 8 | `bestnode.tray.enabled=false` and the General switch | `SettingsFileTests#theTrayIconIsWrittenOnlyWhenSwitchedOff`, `PUT /api/tray`, `Tray` switches on `ClientSettings.tray`; `StatusNotifierTests#leavesTheBusWhenNoLongerShown`, `#leavesNothingBehindWhenSwitchedOffWhileOpening` | pass |
| 9 | One icon after a self-update switch, old class loader released | `LauncherTests#leavesOneTrayIconAndReleasesTheVersionsSwitchedAwayFrom` (tray stand-in held where every version sees it; after two switches only the newest icon, the first version's loader collected; the test fails when the stand-in is not removed) | pass |
| 10 | `TrayMenuTests`, `StatusNotifierTests` on a bus | as above; `Event` "clicked" per item, `Activate`, `GetLayout`, `GetGroupProperties`, labels with `_` escaped | pass |
| 11 | ArchUnit unchanged apart from the two wrappers; no process | client `./gradlew build` (ArchUnit); `AwtTray` and `StatusNotifier` are the only new `@SchedulerWrapper`s (ADR 1008) | pass |
| 12 | User docs | client README: "The tray icon" (menu, Windows overflow, GNOME AppIndicator extension, Waybar), configuration table | pass |

Also run: client `./gradlew build` (all tests, ArchUnit, frontend `tsc`, vitest, `palette.test.ts`).

## Deviations from the spec

- **Windows/macOS screenshot in CI, not in the release workflow** (question 9): the `tray` job runs on GitHub's free
  hosted runners whenever the tray code changes, so a broken icon shows before a release, not at the tag.
- **Connect's target:** the server marked connect-at-start, else the one last connected, else the only one; with
  several and none marked, the menu has no Connect and Open BestNode leads there.
- **The `ask=` links open the dialogs unconditionally;** the dialogs themselves say when there is nothing to wait for.
- **The launcher touches AWT** on Windows and macOS before it starts a client version (client ADRs 1005, 1008); not
  in the spec, found in the review.

## Notes

- Interactive checks on real desktops are left to Peter's first installs: hover and clicks on Windows 11 and macOS,
  and the AppImage on his Linux desktop (open question 9 of the spec: which desktop).
