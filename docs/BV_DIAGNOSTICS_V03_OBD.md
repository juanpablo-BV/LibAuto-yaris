# OBD readiness check - Diagnostics 0.3

With the car parked:

1. Open BV Headunit Diagnostics, then Diagnóstico OBD-II / Bluetooth.
2. Inventory Bluetooth clásico / USB. This reports Android's adapter, bonded devices and USB VID/PID; it does not connect by SPP or claim USB.
3. If available, connect the BLE OBD adapter physically to the vehicle and switch ignition on. First test with wireless AA stopped. Do not pair unrelated devices.
4. Tap Buscar dispositivos BLE. Grant location permission if requested and tap again; enable location if Android requires it. Scan ends after 10 seconds.
5. Select only your known OBD adapter (e.g. V-LINK). GATT discovery runs for at most 12 seconds, then closes. Failure is recorded and does not change the ECU.
6. Share the result OBD-II as text. The same entries also appear in the existing diagnostic log.

The result confirms Android-level BLE visibility and, on success, GATT connection/service discovery, **not** ELM327 protocol communication or compatibility with vehicle-specific PIDs. No OBD or ECU commands are sent. Next validate the actual read-only ELM transport and supported PIDs once the adapter is available.