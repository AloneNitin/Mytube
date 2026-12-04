#!/usr/bin/env python3
"""Syntax-check every inline JavaScript block in the Klyro WebView page."""
import pathlib
import re
import subprocess
import sys
import tempfile

if len(sys.argv) != 2:
    raise SystemExit("Usage: check_inline_js.py <html-file>")

html_path = pathlib.Path(sys.argv[1])
html = html_path.read_text(encoding="utf-8")
blocks = re.findall(r"<script\\b[^>]*>([\\s\\S]*?)</script\\s*>", html, re.IGNORECASE)
if not blocks:
    raise SystemExit(f"No inline script blocks found in {html_path}")

failed = False
for index, source in enumerate(blocks, start=1):
    if not source.strip():
        continue
    with tempfile.NamedTemporaryFile("w", suffix=".mjs", encoding="utf-8") as temp:
        temp.write(source)
        temp.flush()
        result = subprocess.run(
            ["node", "--check", temp.name],
            text=True,
            capture_output=True,
            check=False,
        )
    if result.returncode:
        failed = True
        print(f"Inline script {index} has a syntax error:")
        print(result.stdout, end="")
        print(result.stderr, end="")
    else:
        print(f"Inline script {index}: syntax OK")

if failed:
    raise SystemExit(1)
print(f"Checked {len(blocks)} inline script block(s) in {html_path}.")
