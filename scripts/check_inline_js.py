#!/usr/bin/env python3
"""Syntax-check every inline JavaScript block in the Klyro WebView page."""
import pathlib
import subprocess
import sys
import tempfile
from html.parser import HTMLParser


class InlineScriptParser(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=False)
        self.in_script = False
        self.current = []
        self.blocks = []

    def handle_starttag(self, tag, attrs):
        if tag.lower() == "script":
            self.in_script = True
            self.current = []

    def handle_data(self, data):
        if self.in_script:
            self.current.append(data)

    def handle_endtag(self, tag):
        if tag.lower() == "script" and self.in_script:
            self.blocks.append("".join(self.current))
            self.current = []
            self.in_script = False


if len(sys.argv) != 2:
    raise SystemExit("Usage: check_inline_js.py <html-file>")

html_path = pathlib.Path(sys.argv[1])
parser = InlineScriptParser()
parser.feed(html_path.read_text(encoding="utf-8"))
blocks = parser.blocks
if not blocks:
    raise SystemExit(f"No inline script blocks found in {html_path}")

failed = False
checked = 0
for index, source in enumerate(blocks, start=1):
    if not source.strip():
        continue
    checked += 1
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
print(f"Checked {checked} inline script block(s) in {html_path}.")
