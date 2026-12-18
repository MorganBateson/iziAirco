## 0.5.3 — unsigned release candidate, code 45 (2026-12-18)

- IZ-045 (#17): activity-based polling intervals per module and randomised, Retry-After-respecting HTTP 429 backoff.
- IZ-046 (#18): passive status-identity diagnostic; existing identity checks unchanged.
- IZ-024 (#3): an invalid HTTP 200 status body is handled as a transient read failure with one read-only retry; no command replay.
- IZ-085 (#66): Fan-only is an ordinary operating mode like Cool, Heat and Dry; write and readback verification unchanged (supersedes the code 44 Fan-only gate).
- IZ-075 (#55): Dutch mode label "Ventileren".
- IZ-012 (#2): an interrupted SILENT request is shown as requested but unconfirmed after reopening.
- IZ-053 (#24): Add searches once and pairs every new verified unit sequentially (Airco 1, 2, 3 …) with explicit per-device TLS trust, followed by a manual-add question; zero results offer log, demo and manual entry.
- Version code 45. Existing package, permissions and local-network security unchanged. Owner signing, hardware acceptance, Play Protect verification and publication pending.

## 0.5.3 — unsigned release candidate (2026-12-18)

- IZ-086: bounded change-only verified status and command-guard diagnostics.
- IZ-031: prioritize verified external settings changes and discard stale pending intent; no automatic replay.
- IZ-050: publish fresh verified preflight status independently of a rejected command outcome.
- IZ-084: correct horizontal vane artwork while preserving existing position numbering and conservative Swing status.
- IZ-085: display reported Fan-only mode, with WF-RAC writes gated on verified unit evidence.
- IZ-022/023: remove unverified HIGH POWER and ECONOMY controls; preserve existing phone/tablet layouts and genuine controls. Protocol research remains open.
- Version code 44. Existing package, permissions and local-network security unchanged. Owner signing, hardware acceptance, Play Protect verification and publication pending.

## 0.5.2 RC12 — unsigned release candidate (2026-12-17)

- IZ-024: bounded recovery of pinned HTTPS command preflight; never replay a sent command.
- IZ-046: shared HTTP 429 cooldown, fresh recovery reads and suppression of confirmed redundant ordinary settings.
- IZ-047: bounded discovery windows, live candidate progress, and lifecycle-safe resolution.
- IZ-050: truthful current/stale status and command feedback, fixed detail status line, clearer diagnostic privacy disclosure.
- IZ-021: conservative observed runtime across local midnight and isolation of physical-device usage.
- IZ-070: refined frosted-glass welcome panel with a subtle aligned light ribbon.
- IZ-083: restore the approved light blue-gray indoor-unit casing.
- Preserve the RC10 removal of the updater/installer, existing package, permissions and local-network security model. Version code 43; device acceptance, signing, Play Protect and publication pending.

## 0.5.2 RC9 — experimental candidate (2026-12-10)

- Experimental local Daikin BRP069 A/B support; single real manufacturer per installation, bounded discovery and add-all, one-time sanitized diagnostic inventory, verified power/mode/setpoint/fan requests. Unsupported functions remain disabled. Hardware acceptance pending.
- Refreshed startup visual artwork, preserving timing; revised pairing and connection test; ascending fan bars with separate Auto.
- Existing Mitsubishi protocol and signing identity retained; no new permissions or external SDK.

# Changelog

## 0.5.2 RC8 · code-quality candidate (IZ-069)

- Based on RC6; preserve accepted launcher, tablet layout, temperature bounds and legitimate Wi-Fi diagnostics without SSID collection.
- Remove unused imports and duplicate callback/route calculations, centralize identical window setup and document critical invariants.
- Remove two unused packaged WebP resources; preserve identical design originals.
- Candidate only; device acceptance and Play Protect verification pending. No change to permissions, signing identity or update security.

## 0.5.2 RC6 · GUI follow-up candidate

- Keep three native tablet panel types: full rows, taller half-width blocks and compact half-width controls. Preview exact grid positions, fill or swap compatible cells, preserve hidden cells and independent tablet layouts per air conditioner. Phone drag behavior retained.
- Disable and gray out temperature step controls at 18 and 30 °C and reject out-of-range commands.
- Short busy label in the header; detailed rate-limit countdown appears once in the detail banner.
- Full-bleed adaptive blue launcher background and separate white izi mark; original legacy PNGs unchanged.
- Includes RC5 security hardening. Candidate only; device rendering, touch interaction and Play Protect verification pending.

## 0.5.2 RC5 · security candidate

- Require a trusted SHA-256 digest for official APK updates and verify it again before installation, retaining package/version/signing checks.
- Schedule the next eligible update check directly; keep six-hour offline deferral and foreground lifecycle handling.
- Validate local HTTPS certificate validity and enforce its pinned fingerprint. Explicit trust confirmation for new local pairing; legacy HTTP support unchanged. First contact remains TOFU, not independent certificate authentication.
- Security candidate only; physical module compatibility and Play Protect verdict pending. No new permissions or signing identity.

## 0.5.2 RC2 · candidate

- Adaptive master-detail overview and selected-unit controls on expanded screens, compact fallback on smaller widths.
- Reorder overview cards by long press and drag, animated insertion space and locally stored stable-ID order; accessible move up/down actions.
- Retain existing RC1 transport behavior and updater. Host layout/order tests added; emulator and physical acceptance pending. Not an official release.

## 0.5.1 · 2026-12-07

- Stop collecting Wi-Fi network names (SSID). Remove previously recorded SSID fields from diagnostic logs and exports, while retaining signal strength and other non-name Wi-Fi metrics.
- Privacy-minimization change; no claim that the Play Protect classification has been resolved.

## 0.5.0

- Add bounded, exportable network diagnostics with timestamped request context and privacy-controlled Wi-Fi identifiers.
- Preserve the last confirmed SILENT value as historical after restart, and refresh via ordinary verified status reads.
- Preserve RC3 connection recovery, command verification and interface.

## 0.5.0 RC3 · 2026-12-06

- Polish content corners, footer waves, mode accents, switches and dialog presentation.
- Separate the charts placeholder from WF-RAC information and use the localized iziairco.app links.
- Pause local device traffic without a suitable route, mark cached status stale, and discard commands that were queued before the network change.
- Correlate delayed command readback and retain SILENT checks and rate limiting.

## 0.5.0 RC2 · 2026-12-06

- Rebuild overview, detail, settings and donation screens around the approved blue designs.
- Keep SILENT verification bounded and show the last reported state when it is stale.
- Record HTTPS body timeout timing and bound fixed-length response reads.

## 0.5.0 RC1 · 2026-12-06

- First new visual candidate: blue gradient headers, white raised cards, page-end waves, refreshed detail, settings and donation presentation.
- SILENT recognizes strictly structured DD status with documented shifted firmware CRC; explicitly flags unprotected tail. No changes to write replay or reduced-status guard.
- Existing controls and diagnostics preserved; historical charts and unverified commands remain pending.

## 0.4.15 RC7 · 2026-12-06

- SILENT: one write and one delayed service readback; diagnostic segment/CRC and lease classification, without raw identifiers.
- Dialog action spacing; opt-in checkbox initially selected, preview frozen export snapshot, clearer privacy paragraphs.

## 0.4.15 RC6 · 2026-12-06

- Optional diagnostic identification and privacy prompt; rounded blue dialogs, full-height demo button, Tapo demo reads.
- Show reported mode including Auto/Fan; external setting notification without inferred lock, live observed runtime values.
- SILENT uses negotiated write API; physical verification pending.

## 0.4.15 RC5 · 2026-12-06

- Avoid inferred external locks after own commands; verify ambiguous refusals without replay.
- Demo unit, filter paired addresses, observed compressor runtime, log export reset confirmation, reconnect message cleanup.
- Additional reduced-status guard; SILENT remains experimental.

## 0.4.15 RC4 · 2026-12-06

- Verified normal-frame compressor and defrost indicators; fault code logging and passive service data display.
- Conservative reduced-status guard, delayed SILENT readback, transient loss retry and mDNS retention.
- External control grace and reported lease countdown; longer response timeout.
- Candidate only; active diagnostics and further protocol research pending.

## 0.4.15 RC3 · 2026-12-06

- Add localized WF-RAC information panel and partial observed daily runtime and energy counters.
- Reuse per-client pinned TLS context/socket factory and avoid redundant HTTPS identity checks within existing 120-second window. Performance not yet benchmarked.
- No instantaneous power value without verified telemetry; no aggregation across multisplit units.

## 0.4.15 RC2 · 2026-12-06

- Disable operating controls while the unit is off; discard queued settings on stop and verify power before sending settings.
- Disable fan adjustment in DRY.
- Experimental explicit SILENT on/off with separate operation-data verification; support varies by unit, and SCM multisplit is not supported by the referenced manual. No automatic probe or write replay.
- HIGH POWER and ECONOMY remain pending verified protocol evidence.

## 0.4.15 RC1 · 2026-12-05

- Show requested control changes immediately while keeping confirmation separate.
- Buffer changes per unit for two seconds, discard changes with no net effect, and combine temperature and fan settings in compatible full frames.
- Verify ambiguous write outcomes by reading status, and preserve newer selections while an earlier command finishes.
- Skip detail redraws when a background read leaves the displayed state unchanged.
- Display candidate versions in the app and logs while continuing to check stable releases.

## 0.4.14 · 2026-12-05 · release candidate 2

- Always show 3D Auto and offer explicit on and off controls, including when support is unknown.
- Always show the outdoor quiet-mode status. Use the air conditioner's remote to change quiet mode on models where iziAirco cannot safely send a command.
- Keep the details scroll position during status refresh and control actions.
- Verify ambiguous 3D Auto write responses with read-only status checks, and show requested, verifying and confirmed states.
- Compare verified HTTP and HTTPS status timings and save a transport preference for each air conditioner.
- Use white labels on primary blue actions.

## 0.4.13 · 2026-12-05 · test build

- Recover a known WF-RAC module's IP address after verifying its identity and existing TLS pin.
- Check stable GitHub Releases for signed iziAirco updates, with progress, cancellation and Android confirmation.
- Include network context, module metadata and request statistics in connection log exports.
- Expose 3D Auto only after a validated active state has been observed for that air conditioner.

## 0.4.12 · 2026-12-05 · test build

- Share communication pacing and HTTP 429 cooldown between known addresses of the same module.
- Combine rapid temperature changes and respect confirmed foreign write locks.

## 0.4.11 · 2026-12-04 · test build

- Remember the verified HTTP or HTTPS transport and distinguish TLS failures from recognized plaintext replies.
- Respect HTTP 429 and retain the last valid status during a temporary failure.
