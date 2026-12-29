# BV Launcher 0.3 — dashboard from Juan Pablo's sketch

- Left: clock, home, audio, vehicle data, settings.
- Center left: actual Android Auto video stream (not a separately extracted Google Maps feed). The right side of AA has a status/notice and audio-control card; previous, play/pause and next use the existing AA media input channel. Phone notification and track/cover metadata are not yet bridged.
- Right band: instantaneous fuel economy (OBD pending), last measured full-to-full average, and a working fill-up form: liters, MXN paid, odometer, full/partial. It saves local history and calculates measured full-to-full economy including intervening partial fills. Bottom band: coolant, transmission temperature, ECU/adapter voltage, DTCs and oil temperature; all unavailable until validated. Tapping any mechanical indicator opens BV Headunit Diagnostics. Oil temperature is provisional; use a supported alternative if ECU does not expose it. Data page allows sharing CSV text to back up fill history.
- Bottom right: three quick DSP presets (disabled until the vendor's actual profile switching interface is verified); the native DSP app remains accessible from Audio. BV opens the app drawer.
- In Settings, adjust the fuel band's width (11–22%) and mechanical band's height (14–25%). Geometry changes immediately without renegotiation. If the negotiated stream differs, preserve its aspect with letterboxing. Reconnect AA for the panel profile to negotiate the new area. Default dashboard profile can be disabled through technical settings while disconnected; then use native screen aspect or the conventional 480p/720p/1080p frame.
- A negotiated AA stream uses one supported encoded frame with margins. The same active rectangle is used by native AA input, the local clipped viewport and inverse touch mapping. The service owns negotiated geometry; home/expand/resize does not restart the decoder or the session. Fullscreen scales the current image without distortion; a near-square dashboard profile cannot fill a widescreen without bars. To fill widescreen, select the fullscreen/native profile before reconnecting.
- Existing illumination service and recovery watchdog from 0.2 are retained. No permanent signing migration was bundled.

## Acceptance test (parked)
1. Install; verify geometry on headunit, no clipped controls and day/night switching physical lights.
2. Connect AA in the default BV profile. Record whether phone accepts margins and check all four edges, swipe and pinch within projection. Export logs if the phone rejects or video has padding/black screen.
3. Tap Ampliar AA / BV Inicio repeatedly. Verify no USB reconnection, no touch offset, audio uninterrupted. Large view may have side bars.
4. In Ajustes adjust band percentages and return to Inicio. AA should remain connected; reconnect explicitly to test new negotiated aspect.
5. Test the standard profile as fallback (disconnected → technical settings → uncheck Adaptar AA al panel BV).
6. Record sample full and partial fills while parked, verify CSV and measured full-to-full average. Use actual refuels for the persistent log.\n7. Test AA media controls and BV app drawer. DSP, instant fuel and mechanical placeholders must not imply measured values or functioning profiles.
