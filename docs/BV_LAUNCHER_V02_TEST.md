# BV Launcher 0.2 - stability acceptance checks

Test on the K2401 with the vehicle stationary, using the same phone and cable/settings as v0.1. Preserve the v0.1 APK as a rollback. The package ID and compatibility target are unchanged; an Android update still requires the same signing certificate.

1. Start AA from cold boot (USB). Check map, touch and audio.
2. Open and close native radio, Bluetooth music, phone, settings and apps; return to BV Home after each. Repeat 5 times. The existing USB/AA session should stay active, or report a real disconnect. Check logs for `projection state refresh`, `videoOverlayResume`, `videoOverlayWatchdog`. An idle/static frame must not trigger an automatic AA restart.
3. Expand/minimize AA repeatedly, use Home after opening a tab, verify touch at corners and audio in AA.
4. Switch lights off/on/off with the physical switch and check the existing automatic map and launcher theme.
5. Intentionally unplug/replug the phone once; verify the launcher shows the actual disconnection and normal connection path.
6. Repeat with wireless AA if used. Check native Bluetooth music separately; MCU/profile routing may still interrupt a real session.
7. If the image freezes, export the diagnostic log before restarting. Record which app was opened, whether AA audio kept playing, and whether the phone still showed a connected AA session.

No automatic transport restart is performed by the overlay watchdog. It only attempts a bounded renderer/surface recovery. Actual transport-loss handling remains unchanged.