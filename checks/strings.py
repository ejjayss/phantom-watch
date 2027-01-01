#!/usr/bin/env python3
"""One owner per string: app res keeps platform text, shared owns what it renders."""

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP = ROOT / "app/src/main/res/values/strings.xml"
SHARED = ROOT / "shared/src/commonMain/composeResources/values/strings.xml"
RES_ROOTS = [ROOT / "app/src/main/res", ROOT / "shared/src/commonMain/composeResources"]
KT_ROOTS = [ROOT / "app/src/main", ROOT / "shared/src", ROOT / "web/src"]

TEXT_LITERAL = re.compile(r'\bText\(\s*(?:text\s*=\s*)?("(?:[^"\\]|\\.)*")')
DESC_LITERAL = re.compile(r'\bcontentDescription\s*=\s*("(?:[^"\\]|\\.)*")')


def keys(path):
    text = path.read_text()
    return set(re.findall(r'<(?:string|plurals)\b[^>]*\bname="([^"]+)"', text))


def used(pattern, roots):
    found = set()
    for root in roots:
        for p in root.rglob("*.kt"):
            found |= set(re.findall(pattern, p.read_text(errors="replace")))
    return found


def literal_ui_text():
    """Static text passed straight to Text or contentDescription, bypassing res."""
    found = []
    for root in KT_ROOTS:
        for path in root.rglob("*.kt"):
            text = path.read_text(errors="replace")
            for pattern in (TEXT_LITERAL, DESC_LITERAL):
                for match in pattern.finditer(text):
                    value = match.group(1)
                    if "$" in value:
                        continue
                    line = text.count("\n", 0, match.start()) + 1
                    found.append(f"{path.relative_to(ROOT)}:{line}: {value}")
    return found


def locale_parity():
    """Shipped locales match their base keys and exist in both resource trees."""
    problems = []
    locales = []
    for root in RES_ROOTS:
        base = keys(root / "values/strings.xml")
        found = {}
        for directory in sorted(root.glob("values-*")):
            path = directory / "strings.xml"
            if not path.is_file():
                continue
            found[directory.name] = keys(path)
            for key in sorted(base - found[directory.name]):
                problems.append(f"{path.relative_to(ROOT)}: missing {key}")
            for key in sorted(found[directory.name] - base):
                problems.append(f"{path.relative_to(ROOT)}: extra {key}")
        locales.append(set(found))
    for name in sorted(locales[0] ^ locales[1]):
        problems.append(f"{name}: locale present in only one resource tree")
    return problems


def main():
    app_keys = keys(APP)
    shared_keys = keys(SHARED)
    problems = locale_parity()

    for key in sorted(app_keys & shared_keys):
        problems.append(f"{key}: defined in both app and shared resources")

    app_used = used(r"R\.string\.(\w+)", [ROOT / "app/src/main"])
    for key in sorted(app_used - app_keys - shared_keys):
        problems.append(f"{key}: used by app code but defined nowhere")

    app_plurals = used(r"R\.plurals\.(\w+)", [ROOT / "app/src/main"])
    for key in sorted(app_plurals - app_keys - shared_keys):
        problems.append(f"{key}: plural used by app code but defined nowhere")

    shared_used = used(r"Res\.string\.(\w+)", [ROOT / "shared/src", ROOT / "web/src"])
    for key in sorted(shared_used - shared_keys):
        problems.append(f"{key}: used by shared code but missing from shared resources")

    shared_plurals = used(r"Res\.plurals\.(\w+)", [ROOT / "shared/src", ROOT / "web/src"])
    for key in sorted(shared_plurals - shared_keys):
        problems.append(f"{key}: plural used by shared code but missing from shared resources")

    for spot in literal_ui_text():
        problems.append(f"hardcoded UI text, move to strings.xml: {spot}")

    if problems:
        for p in problems:
            print(f"FAIL {p}")
        print(f"\n{len(problems)} problem(s)")
        return 1
    print(f"strings ok: {len(app_keys)} app, {len(shared_keys)} shared, no overlap")
    return 0


if __name__ == "__main__":
    sys.exit(main())
