"""Compares results.tsv with expected.tsv in the folder of scripts/ocr-bench.sh, and prints a score."""
import csv
import difflib
import re
import sys
from pathlib import Path

FIELDS = ["composer", "title", "part"]


HEADER = ["file", *FIELDS]
LINK = re.compile(r'^=HYPERLINK\("(.*)"\)$', re.IGNORECASE)


def text(path):
    data = path.read_bytes()
    if data[:2] in (b"\xff\xfe", b"\xfe\xff"):  # Excel's "UTF-16 Unicode Text".
        return data.decode("utf-16")
    try:
        return data.decode("utf-8-sig")  # Numbers and Excel can add a BOM.
    except UnicodeDecodeError:
        return data.decode("mac_roman")  # Excel for Mac's "Tab delimited Text".


def rows(path):
    """The rows of a TSV by file name. A header row and a file name as a link (expected.tsv) are allowed."""
    if not path.exists():
        return {}
    found = {}
    for cells in csv.reader(text(path).splitlines(), delimiter="\t"):
        if not cells or not cells[0].strip() or cells[:1] == HEADER[:1]:
            continue
        link = LINK.match(cells[0].strip())
        name = link.group(1).replace('""', '"') if link else cells[0]
        found[name] = (cells + [""] * 6)[1:6]
    return found


def write_expected(path, results):
    """expected.tsv with a header, and each file name as a link that opens the PDF next to it."""
    # Not quoted as CSV: Excel reads a quoted formula as text, and the link would not work.
    lines = ["\t".join(HEADER)] + [
        "\t".join([f'=HYPERLINK("{name.replace(chr(34), chr(34) * 2)}")', *r[:3]])
        for name, r in sorted(results.items())
    ]
    path.write_text("\n".join(lines) + "\n")


def norm(text):
    return " ".join(text.split()).casefold()


def misses(got, want):
    return [f"{field}: {got[i]!r} for {want[i]!r}" for i, field in enumerate(FIELDS) if norm(got[i]) != norm(want[i])]


folder = Path(sys.argv[1])
results = rows(folder / "results.tsv")
expected_path = folder / "expected.tsv"
if not results:
    sys.exit("No PDFs in the folder.")
if not expected_path.exists():
    write_expected(expected_path, results)
    print(f"Wrote {expected_path} from what OCR reads now. Correct it to what each page says, then run again.")
    sys.exit(0)
expected = rows(expected_path)
if not expected:
    sys.exit(f"{expected_path} is empty.")
previous = rows(folder / "results.prev.tsv")
exact = [0, 0, 0]
close = [0.0, 0.0, 0.0]
worse = []
for name, want in sorted(expected.items()):
    got = results.get(name)
    if got is None:
        print(f"GONE {name}: in expected.tsv, but not in the folder")
        continue
    wrong = misses(got, want)
    for i in range(3):
        exact[i] += norm(got[i]) == norm(want[i])
        close[i] += difflib.SequenceMatcher(None, norm(got[i]), norm(want[i])).ratio()
    if name in previous and len(wrong) > len(misses(previous[name], want)):
        worse.append(name)
    error = f" {got[4]}" if got[4].startswith("ERROR") else ""
    print(f"{'ok  ' if not wrong else 'MISS'} {name} ({got[3]} ms){error}" + "".join(f"\n       {m}" for m in wrong))
for name in sorted(set(results) - set(expected)):
    print(f"NEW  {name}: not in expected.tsv, so not counted")
n = sum(name in results for name in expected)
if n:
    print(f"\n{n} scans. Exact: " + ", ".join(f"{f} {exact[i]}/{n}" for i, f in enumerate(FIELDS)))
    print("Similarity: " + ", ".join(f"{f} {close[i] / n:.1%}" for i, f in enumerate(FIELDS)))
    print(f"Total exact: {sum(exact)}/{3 * n}")
if previous:
    print("Worse than the run before: " + (", ".join(worse) if worse else "none"))
