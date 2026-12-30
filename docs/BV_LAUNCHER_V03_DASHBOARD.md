# BV Launcher 0.3.4 — configurable nighttime illumination

## Layout and projection

- Home: actual Android Auto video (including its own navigation, app rail, notifications and multimedia); no duplicate AA chrome, screenshot, stretched video or map crop.
- Default right fuel band and lower mechanical band: 12% each. In Ajustes, adjust 10–20% and keep the bands linked to preserve the largest exact 16:9 rectangle, or unlink to adjust them independently. Restablecer restores both to 12% and linked mode.
- At 1280 × 720, the upper-left 16:9 projection is 1120 × 630 pixels with the narrow gutters, about 76.56% of the whole physical area (nominal 77.44% before separations). Equal 12% bands retain their original locations. The screen's actual aspect ratio may vary; the linked view fits AA rather than stretching.
- The service owns the negotiated AA geometry. The same active rectangle drives video fit and the inverse touch mapping. Reconnect after changing the negotiated aspect; visual resizing and fullscreen scaling alone do not restart the connection, decoder, or SurfaceView. Fullscreen may have letterboxing on non-16:9 panels or when the session uses a different negotiated aspect. Existing technical fallback for conventional 480/720/1080 frames is unchanged.

## Appearance and provisional values

- Original beveled graphite surfaces with inward-fading reflections, solid borders and small gutters. White data in daylight. In Settings > Iluminación > Color nocturno, choose white (default) or a customizable pale-yellow-to-lime-green ramp with independent intensity (65–100%), visible preview and exact RGB hex. The user can tune against the physical buttons. Save persists locally; cancellation preserves the previous selection. When the lights switch, the existing effective illumination signal applies the user's night palette. The selector does not touch the MCU, AA protocol, video geometry or session state.
- Unmodified Liberation Sans Regular/Bold bundled with the SIL OFL license (open approximation of the period's neo-grotesque typography; **not** confirmed Toyota OEM font).
- Demo enabled by default, visibly labelled BV / DEMO. R.inst 15.8 km/L, R.prom 14.5 km/L, motor 89°C, trans 74°C, volt 13.9V, DTC 0 and oil 96°C are illustrative strings only, not measured or recorded. Disable DEMO in Ajustes to display unavailable markers; recorded, measured full-to-full average can then appear. Until validated, even a simulated zero DTC cannot assert vehicle health.
- DSP presets 1–3 can select and highlight a **simulated** profile in demo mode (toast confirms it does not change sound). No actual vendor DSP command has been established; disabled in non-demo mode. Native DSP app remains accessible via Audio.

## Working functions

- Right band: a real refuel form (liters, cost MXN, total odometer, full/partial flag), retained local history, measured full-to-full average including partial fills, and CSV sharing in Datos. Mock values must never seed or modify the fuel log.
- Lower band: compact two-line mechanical cards open BV Headunit Diagnostics; support for individual vehicle PIDs is pending. Ampliar AA toggles fullscreen; BV button opens native app list and access to native Home, Audio, Datos and Ajustes. Returning to Home refreshes the connected AA projection without intentional disconnect.
- Existing illumination detection and recovery paths are unchanged. No root or signing changes.

## Parked acceptance checklist

1. Check install, both bands at 12%, full AA and mini view, all touch edges, no clipped controls.
2. Change linked band setting 10–20%, confirm equal proportions, then unlink and test independent adjustment. Reconnect to re-negotiate if necessary. Test fallback if phone rejects margins.
3. Cycle the vehicle lights: confirm white day data, white or customized night data, the persisted selected color, and independently verify map mode. Try the preview even during daylight; Cancel preserves the old selection. Confirm AA stays connected when saving a color.
4. Check DEMO label and sample values; turn DEMO off, confirm no fake vehicle values are shown. Test three simulated DSP choices, verify they do not claim actual audio changes.
5. Tap mechanical cards, confirm Diagnostics opens, navigate BV app drawer and back to AA. Enter only authorized test fuel records while parked; export and check history / average.
6. Verify debug signature before reinstall; back up fuel history before uninstalling.
