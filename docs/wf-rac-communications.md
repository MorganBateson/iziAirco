# WF-RAC communication and outdoor quiet mode

## Outdoor quiet mode

The WF-RAC reference describes a dedicated operation-data read for segment
`0xDD`, separate from the regular status. Its observed response has selector
`0x80` and uses bit `0x20` of the next byte for the state. The write uses
segment `0x21` with operand `0x01` for on and `0x00` for off, followed by two
`0xFF` bytes. A refusal or malformed response to that write can accompany an
applied change. Confirmation therefore needs a separate `0xDD` read.

The existing iziAirco decoder already locates the variable-length receive
trailer, and the encoder computes the CRC-16/CCITT for both outgoing blocks.
The normal decoder interprets temperature segments. The operation-data
exchange would require a dedicated codec path and validation of the receive
frame. The reference documents a different checksum range on received frames
for some bridge firmware, leaving the last two data bytes outside that checksum.

Outdoor quiet mode remains hidden in 0.4.12. The reference reports an indoor
unit switching off on an operation-data read carried in a command frame with
no state-change bits. Such a read can also take or renew the module's write
lock. The bridge type does not reliably predict the indoor unit's behaviour.
The quiet-state bit itself also does not establish that a shared outdoor unit
honours the setting. The app therefore sends no capability probes or quiet-mode
commands and records no negative capability decision on missing or ambiguous
data. Enabling this feature requires evidence of a safe read on the particular
installation and a reliable indication that the outdoor unit supports the
function.

## Review of the existing client

| Area | Finding and decision for 0.4.12 |
| --- | --- |
| Serialization | 0.4.11 already serialized requests by address and known module, including registration and multi-request operations. Known module identities now share pacing and rate-limit state across addresses. Verification with a known identity uses that module's queue. Unidentified verification remains exclusive until the app knows which physical module it reached. |
| Pacing | Kept the existing one-second pause after a request, now also between requests through known aliases. The reference reports a one-second minimum and the available iziAirco logs show no reason to adopt a different fixed interval. |
| HTTP 429 | 0.4.11 already checks the status before parsing JSON, handles both Retry-After formats, applies bounded exponential back-off for repeated refusals, and retains the last valid status. Known aliases now observe the same cooldown. |
| Transport and TLS | Kept the saved protocol and per-module certificate pin, established on first use. A timeout, ambiguous TLS failure or changed certificate does not cause a downgrade. A first connection still relies on the trust-on-first-use model. |
| Write lock | Capture the reported deadline from ordinary status reads. Defer a write when the response identifies another client and gives a valid deadline. The generic `local` value does not identify a client. After a possibly lock-related refusal, log what the next ordinary status can establish. Code 2 alone does not establish a lock. Existing account recovery remains bounded to one registration recovery and one command retry, with the original identity. |
| Rapid controls | Temperature taps use a short quiet period and the latest pending target. Changes to other controls queued behind a read retain their own value and are submitted in order of last user intent. Failed reads or writes clear pending changes with feedback. |
| Discovery | Searching uses DNS-SD/mDNS without opening WF-RAC sockets. Verification occurs on saving a selection or manual address. Known IP duplicates are rejected before verification; module identity is checked before accepting new addresses. Automatic IP recovery would require separate checks for network context, identity and the saved certificate pin. |

Technical details are documented in the [WF-RAC module reference][wfrac],
especially sections 2.5–2.8, 3.2 and 5.3–5.4. The implementation uses
iziAirco's existing Java client, UI and translations.

[wfrac]: https://github.com/blues-sechseck/Mitsubishi-WF-RAC-Integration/blob/main/docs/wf-rac-module-reference.md

## Local recovery, diagnostics and 3D Auto in 0.4.13

Recovery starts after two connection-stage failures or a confirmed identity mismatch and tries mDNS first. A read timeout after sending a request, a TLS error and an HTTP 429 do not trigger recovery. An mDNS name is only a sorting hint. The candidate must be on the active local link, return the previously saved identity and provide a fresh status. HTTPS recovery requires the existing matching pin; neither protocol nor pin changes during recovery. The fallback covers at most four nearby addresses and only runs on an Android Network already verified by a successful exchange with a paired module in this process. Recovery keeps existing entries, settings and logs. A failed manual command is never replayed during recovery. Before a manual write or registration, a known endpoint's identity is checked again. The periodic read path also rechecks identity every two minutes. Legacy HTTP does not authenticate a device cryptographically.

The client consults Android network capabilities and treats cellular-only or VPN routes as unsuitable for automatic local discovery. With the current target SDK 34 the Android 17 local network runtime permission is not required. Revisit this on target SDK 37. See [Android NSD](https://developer.android.com/reference/android/net/nsd/NsdManager) and [local network permission](https://developer.android.com/privacy-and-security/local-network-permission).

Exported statistics cover requests since opening the app or resetting the log. Historical event lines retain their own timestamps. The app records the active transport and whether the endpoint replied, without recording addresses, SSIDs, identities or credentials in the new events. The active network is not assumed to be the home network. Routine successful status traces remain sampled; counters include all requests.

3D Auto is the documented Entrust bit in the regular reply. Evidence requires the active bit in a checksum-validated status, saved per unit and firmware/model profile. An off bit or the legacy fixed value is insufficient to establish capability; the app hides the control on unverified units. A physical remote can establish an active-state observation without a probe write by the app. A manual vane command clears Entrust, and the 3D Auto button uses confirmed readback. Enabling is limited to on-state AUTO, COOL and HEAT. Sources: [WF-RAC framing and bit layout][wfrac], [MHI user manual](https://www.mhih-ac.com/storage/media/pdf/SRK-YL-S/SRK-YL-S_User%20manual.pdf#page=11), [MHI technical data for cooling and heating](https://kondi.kiev.ua/images/cat/MHI/byt/09-SRK-DB-087D.pdf#page=31).
