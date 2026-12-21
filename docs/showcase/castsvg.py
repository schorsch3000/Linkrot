#!/usr/bin/env python3
"""Turns the asciicast of record.py into an animated SVG for the README: castsvg.py demo.cast demo.svg.

A small terminal (text, CR, LF, erase to the end of the line, colors and bold/dim) replays the output; every line of the
screen becomes one <text> per state it goes through, shown from one change of that line to the next by SMIL <set>s
that hang off a master clock, so the whole recording loops. Standard library only, no Node: it replaces svg-term-cli,
whose dependencies were years out of date.
"""
import html
import json
import re
import sys

HOLD = 4.0  # seconds the last screen stays before the loop starts again
PAD = 12  # pixels around the text, inside the window
TITLE_BAR = 30  # pixels for the three buttons of the window
CELL_W, CELL_H, FONT_SIZE = 10, 21.7, 16.7  # pixels of a character cell, as svg-term drew them
FONT = "Monaco, Consolas, Menlo, 'DejaVu Sans Mono', monospace"
BG, FG = "#282d35", "#b9c0cb"
COLORS = {30: "#3f4451", 31: "#e06c75", 32: "#a8cc8c", 33: "#dbab79", 34: "#71bef2", 35: "#d290e4", 36: "#66c2cd",
          37: "#b9c0cb"}
for code, color in list(COLORS.items()):
    COLORS[code + 60] = color  # the bright colors look the same

SEQUENCE = re.compile(r"\x1b\[([0-9;?]*)([A-Za-z])|\x1b.|[\r\n]|[^\x1b\r\n]+", re.S)


class Screen:
    def __init__(self, cols, rows):
        self.cols, self.rows = cols, rows
        self.lines = [[] for _ in range(rows)]  # of (char, style)
        self.row = self.col = 0
        self.style = (None, False, False)  # color, bold, dim

    def feed(self, data):
        for m in SEQUENCE.finditer(data):
            text = m.group(0)
            if m.group(2) == "m":
                self.sgr(m.group(1))
            elif m.group(2) == "K":
                del self.lines[self.row][self.col:]
            elif text == "\r":
                self.col = 0
            elif text == "\n":
                self.row += 1
                if self.row == self.rows:
                    self.lines = self.lines[1:] + [[]]
                    self.row -= 1
            elif not text.startswith("\x1b"):
                for char in text:
                    self.put(char)

    def put(self, char):
        if self.col >= self.cols:
            self.feed("\r\n")
        line = self.lines[self.row]
        line.extend([(" ", (None, False, False))] * (self.col - len(line) + 1))
        line[self.col] = (char, self.style)
        self.col += 1

    def sgr(self, params):
        color, bold, dim = self.style
        for p in [int(p) for p in params.split(";") if p.isdigit()] or [0]:
            if p == 0:
                color, bold, dim = None, False, False
            elif p == 1:
                bold = True
            elif p == 2:
                dim = True
            elif p == 22:
                bold = dim = False
            elif p == 39:
                color = None
            elif p in COLORS:
                color = p
        self.style = (color, bold, dim)

    def snapshot(self):
        return [tuple(line) for line in self.lines]


def runs(line):
    """The line as (column, text, style) runs of the same style, without the blanks at the end."""
    out = []
    for col, (char, style) in enumerate(line):
        if out and out[-1][2] == style and out[-1][0] + len(out[-1][1]) == col:
            out[-1][1] += char
        else:
            out.append([col, char, style])
    while out and not out[-1][1].strip():
        out.pop()
    if out:
        out[-1][1] = out[-1][1].rstrip()
    return out


def text_element(y, line, begin, end):
    spans = []
    for col, text, (color, bold, dim) in runs(line):
        attrs = ""
        if color is not None:
            attrs += f' fill="{COLORS[color]}"'
        if bold:
            attrs += ' font-weight="700"'
        if dim:
            attrs += ' opacity=".6"'
        # every stretch of words at its own column: browsers collapse runs of blanks, the columns of a table with them
        for words in re.finditer(r"\S+(?: \S+)*", text):
            spans.append(f'<tspan x="{(col + words.start()) * CELL_W}"{attrs}>{html.escape(words.group(0))}</tspan>')
    return (f'<text y="{y:.2f}" visibility="hidden">{"".join(spans)}'
            f'<set attributeName="visibility" to="visible" begin="l.begin+{begin:.3f}s" end="l.begin+{end:.3f}s"/>'
            f"</text>")


def render(cast):
    header, *events = cast.splitlines()
    header = json.loads(header)
    cols, rows = header["width"], header["height"]
    screen = Screen(cols, rows)
    frames = []  # (time, screen)
    for event in events:
        t, kind, data = json.loads(event)
        if kind != "o":
            continue
        screen.feed(data)
        if frames and frames[-1][0] == t:
            frames.pop()
        frames.append((t, screen.snapshot()))
    duration = frames[-1][0] + HOLD

    texts = []
    for row in range(rows):
        y = PAD + TITLE_BAR + (row + 0.77) * CELL_H
        changes = []  # (time, line) whenever the line changes
        for t, lines in frames:
            if not changes or changes[-1][1] != lines[row]:
                changes.append((t, lines[row]))
        for i, (t, line) in enumerate(changes):
            end = changes[i + 1][0] if i + 1 < len(changes) else duration
            if runs(line):
                texts.append(text_element(y, line, t, end))

    width = cols * CELL_W + 2 * PAD + 2 * PAD
    height = rows * CELL_H + TITLE_BAR + 2 * PAD
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width:.0f}" height="{height:.0f}" '
        f'viewBox="0 0 {width:.0f} {height:.0f}">'
        f'<rect width="100%" height="100%" rx="5" fill="{BG}"/>'
        '<circle cx="20" cy="20" r="6" fill="#ff5f58"/><circle cx="40" cy="20" r="6" fill="#ffbd2e"/>'
        '<circle cx="60" cy="20" r="6" fill="#18c132"/>'
        # the clock the lines hang off: it starts again when it ends
        f'<rect width="0" height="0"><animate id="l" attributeName="x" from="0" to="0" dur="{duration:.3f}s" '
        'begin="0s;l.end"/></rect>'
        f'<g transform="translate({2 * PAD} 0)" font-family="{html.escape(FONT)}" font-size="{FONT_SIZE}" '
        f'fill="{FG}" xml:space="preserve">'
        + "".join(texts)
        + "</g></svg>\n"
    )


def main():
    if len(sys.argv) != 3:
        sys.exit("usage: castsvg.py IN.cast OUT.svg")
    with open(sys.argv[1], encoding="utf-8") as f:
        svg = render(f.read())
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        f.write(svg)


if __name__ == "__main__":
    main()
