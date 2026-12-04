#!/usr/bin/env python3
"""Check the structure and format arguments of the bundled translations."""
import json
import re
import sys
from collections import Counter
from pathlib import Path

LANGUAGES = Path(__file__).resolve().parents[1] / "assets/languages"
TAG = re.compile(r"[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*")
SLOT = re.compile(r"%[1-9][0-9]*\$[sd]")
ESCAPE = re.compile(r"%%")
REQUIRED = {"en", "nl", "de", "ja"}


def no_duplicate_fields(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate JSON key {key!r}")
        result[key] = value
    return result


def read(path):
    data = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=no_duplicate_fields)
    if not isinstance(data, dict):
        raise ValueError("the top-level value must be an object")
    if not TAG.fullmatch(data.get("code", "")):
        raise ValueError("invalid language tag")
    if not re.fullmatch(r"[A-Z]{2}", data.get("region", "")):
        raise ValueError("region must have two uppercase letters")
    if not isinstance(data.get("name"), str) or not data["name"].strip():
        raise ValueError("name must contain the language's native name")
    if "translator" in data and not isinstance(data["translator"], str):
        raise ValueError("translator must be text if present")
    if "order" in data and type(data["order"]) is not int:
        raise ValueError("order must be an integer if present")
    strings = data.get("strings")
    if not isinstance(strings, dict) or not strings:
        raise ValueError("strings must be a non-empty object")
    for key, value in strings.items():
        if not isinstance(value, str) or not value.strip():
            raise ValueError(f"{key}: expected non-empty text")
        if SLOT.search(value) and "%" in SLOT.sub("", ESCAPE.sub("", value)):
            raise ValueError(f"{key}: use %% for a literal percent sign in a formatted string")
    return data


def main():
    errors = []
    languages = {}
    for file in sorted(LANGUAGES.glob("*.json")):
        try:
            language = read(file)
            code = language["code"].lower()
            if code in languages:
                raise ValueError(f"language {code!r} is already defined in {languages[code][0].name}")
            languages[code] = (file, language["strings"])
        except (ValueError, TypeError, OSError) as exc:
            errors.append(f"{file.name}: {exc}")
    if not REQUIRED.issubset(languages):
        errors.append("missing bundled languages: " + ", ".join(sorted(REQUIRED - languages.keys())))
    if "en" in languages:
        english_file, english = languages["en"]
        if english_file.name != "en.json":
            errors.append("the English fallback must be named en.json")
        for code, (file, messages) in languages.items():
            missing = english.keys() - messages.keys()
            extra = messages.keys() - english.keys()
            if extra:
                errors.append(f"{file.name}: unknown keys: {', '.join(sorted(extra))}")
            if missing:
                summary = f"{file.name}: {len(missing)} missing keys; English is used for those entries"
                if code in REQUIRED:
                    errors.append(summary)
                else:
                    print(summary)
            for key in messages.keys() & english.keys():
                if Counter(SLOT.findall(messages[key])) != Counter(SLOT.findall(english[key])):
                    errors.append(f"{file.name}: format arguments differ for {key}")
    for error in errors:
        print(error, file=sys.stderr)
    if not errors:
        print(f"Checked {len(languages)} languages")
    return bool(errors)


if __name__ == "__main__":
    sys.exit(main())
