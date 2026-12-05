# Changelog

## 0.4.14 · 2026-12-05 · test build

- Always show 3D Auto and offer explicit on and off controls, including when support is unknown.
- Always show the outdoor quiet-mode status. Use the air conditioner's remote to change quiet mode on models where iziAirco cannot safely send a command.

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
