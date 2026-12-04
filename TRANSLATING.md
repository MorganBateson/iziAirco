# Translating iziAirco

The Android app reads the UTF-8 JSON files in [`assets/languages/`](assets/languages/) at startup. The release includes English, Dutch, German and Japanese. English (`en.json`) is also the fallback.

1. Copy `assets/languages/en.json` to a new file, such as `assets/languages/pl.json`.
2. Set `code` to the BCP 47 language tag (for example `pl` or `pt-BR`), `name` to the language's native name (for example `Polski`), and `region` to a two-letter uppercase region code (for example `PL`). The flag comes from the region. You can optionally add `translator` and remove the copied `order` field. Languages with no explicit order appear alphabetically after the built-in languages.
3. Translate the values in `strings`. Keep the keys exactly as written. Keep product names such as iziAirco, Tapo, and GoFundMe, and leave technical commands unchanged.
4. Keep placeholders such as `%1$s` (text) and `%2$d` (integer), including their indices and types. You can reorder them to suit your language. In formatted strings, write `%%` for a literal percent sign. Use valid JSON escapes for quotation marks and newlines.
5. Check the file with `python3 scripts/check-translations.py` from the repository root. The check reports duplicate language IDs, invalid JSON, unknown keys, and incompatible placeholders. An omitted key in a new translation uses the English string until you translate it.
6. Open a GitHub pull request containing the new or updated JSON file. Mention the language and whether you tested it in the app. A new APK automatically includes the language in **Settings → Language**. No Java or Android layout changes are needed.

Keep text concise where space is limited. For testing on a device, try a narrower screen and a larger font, and review the mode labels, temperature formatting, dialogs, and error messages in your language.
