# Diagnostics 0.4: read-only OBD-II survey and firmware inventory

## First test on the K2401

- Park the car; use one physically connected OBD adapter at a time. First stop Android Auto wireless and close third-party OBD apps. Turn on ignition; engine running only in a safe, ventilated location if live RPM is needed.
- For Mini ELM327: pair in Android Bluetooth if available, then open Diagnostics > Diagnóstico OBD-II / Bluetooth > Inventario Bluetooth clásico / USB. Select **Probar ELM SPP** for the correct adapter. The alternate SPP option uses an unauthenticated RFCOMM socket only after explicit user confirmation and for an already bonded device; use only if the standard route fails.
- If headunit pairing happens only in the vendor app and the device is absent from Android's bonded-device list, report that fact rather than attempting a hidden socket or firmware change.
- For Vgate BLE: press Buscar dispositivos BLE, grant location if requested and scan again; pick its actual advertisement. Use Inspeccionar GATT if needed, or Probar ELM BLE to use a known verified characteristic layout. If a layout is not recognized, share the discovered UUIDs. The app will not write to an unknown characteristic.
- The worker initializes the ELM adapter (AT commands), queries 01 00 and further supported-PID bitmaps only if the preceding page advertises them, then queries the advertised mode-01 PIDs, prioritizes telemetry, and samples a few repeatedly. Logs raw frames, latency, decoded common values, missing or malformed responses, and untested PIDs. Multiple ECU replies are not assigned without headers. Unknown positive data remains raw.
- Stop or leave activity to close the connection; overall timeout 180 seconds. Export the text report before testing the second adapter. No VIN, DTC erase, actuator tests, module scans or nonstandard vehicle commands.
- A device can advertise a PID and not provide a valid reply. This test does not establish every manufacturer-specific PID or guarantee safe permanent installation. Do not leave the cheap adapter plugged in unattended until standby behavior is measured.

## Root investigation / Codex

- Diagnostics > Inventario de firmware (evaluar root). Share only the whitelisted read-only report.
- On Windows with Android platform-tools on PATH, enable USB debugging through the headunit's own settings only if available, authorize the physically attached PC, and run `powershell -File .\tools\Collect-K2401ReadOnly.ps1` from repository root. No ADB root, su invocation, unlock, reboot, writes, flashing or partition dumps. If the headunit USB ports do not expose the device-side ADB connection, stop and identify a proper port; do not join two USB hosts with an improvised cable.
- Collect the exact stock firmware package (matching full build, board, display/touch, MCU) from the seller/manufacturer, its SHA-256 and a documented recovery route. Export factory settings separately; retain past working APKs. Codex can inspect the package and prepare a device-specific plan. Do not flash a shared patched image or assume standard fastboot support.
- References: K2401 community has reported a Magisk-patched S212417 firmware, but this is not proof of compatibility with our unit. See https://4pda.to/forum/index.php?showtopic=1084167&st=6840 and official Magisk installation warning https://topjohnwu.github.io/Magisk/install.html .
