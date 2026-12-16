#!/usr/bin/env python3
"""Point the release notes' VirusTotal links at the files of this build.

Usage: virustotal-links.py NOTES_IN NOTES_OUT APK MAC_ZIP MSI [USERSCRIPT]

A VirusTotal page is keyed by the file's SHA-256, so the link is known as soon as the file exists;
its scan result appears once the file is uploaded to VirusTotal. In the download table, the row that
starts with "| **Android**" gets the APK's hash, "| **macOS**" the ZIP's, "| **Windows**" the MSI's and,
when given, "| **iOS**" the userscript's (only its installer; the app body it fetches is not in this scan).
"""
import hashlib
import re
import sys

LINK = re.compile(r"(https://www\.virustotal\.com/gui/file/)[0-9a-fA-F]{64}")
ROWS = (("| **Android**", 0), ("| **macOS**", 1), ("| **Windows**", 2), ("| **iOS**", 3))


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def rewrite(text, hashes):
    """Return (new_text, rows_changed)."""
    changed = 0
    lines = text.splitlines(keepends=True)
    for i, line in enumerate(lines):
        for prefix, index in ROWS:
            if index < len(hashes) and line.startswith(prefix):
                new, n = LINK.subn(lambda m: m.group(1) + hashes[index], line)
                if n:
                    lines[i] = new
                    changed += 1
    return "".join(lines), changed


def main():
    notes_in, notes_out, *files = sys.argv[1:]
    if len(files) not in (3, 4):
        sys.exit("usage: virustotal-links.py NOTES_IN NOTES_OUT APK MAC_ZIP MSI [USERSCRIPT]")
    hashes = [sha256(f) for f in files]
    with open(notes_in, encoding="utf-8") as f:
        text, changed = rewrite(f.read(), hashes)
    with open(notes_out, "w", encoding="utf-8") as f:
        f.write(text)
    for (prefix, _), h in zip(ROWS, hashes):
        print(f"{prefix.strip('| *')}: https://www.virustotal.com/gui/file/{h}")
    if changed != len(files):
        print(f"warning: updated {changed} of {len(files)} VirusTotal links; check the download table", file=sys.stderr)


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "--self-test":
        sample = ("| **Android** | [APK](x) | [결과 보기](https://www.virustotal.com/gui/file/" + "a" * 64 + ") |\n"
                  "| **macOS**   | [ZIP](x) | [결과 보기](https://www.virustotal.com/gui/file/" + "b" * 64 + ") |\n"
                  "| **Windows** | [MSI](x) | [결과 보기](https://www.virustotal.com/gui/file/" + "c" * 64 + ") |\n"
                  "Other line https://www.virustotal.com/gui/file/" + "d" * 64 + "\n")
        out, n = rewrite(sample, ["1" * 64, "2" * 64, "3" * 64])
        assert n == 3, n
        assert "1" * 64 in out.splitlines()[0] and "2" * 64 in out.splitlines()[1] and "3" * 64 in out.splitlines()[2]
        assert "d" * 64 in out.splitlines()[3], "rows outside the table stay as they are"
        ios = "| **iOS** | [설치 방법](x) | [결과 보기](https://www.virustotal.com/gui/file/" + "e" * 64 + ") |\n"
        out, n = rewrite(sample + ios, ["1" * 64, "2" * 64, "3" * 64, "4" * 64])
        assert n == 4 and "4" * 64 in out.splitlines()[4], "the iOS row takes the userscript's hash"
        out, n = rewrite(sample + ios, ["1" * 64, "2" * 64, "3" * 64])
        assert n == 3 and "e" * 64 in out.splitlines()[4], "without a userscript the iOS row stays"
        print("self-test ok")
    else:
        main()
