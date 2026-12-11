"""Compares results.tsv with expected.tsv in the folder of scripts/ocr-bench.sh, and prints a score."""
import csv
import difflib
import re
import sys
from pathlib import Path

FIELDS = ["composer", "arranger", "title", "part"]
# A file without a header has the columns of the first version.
OLD_COLUMNS = ["file", "composer", "title", "part", "ms", "lines"]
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
    """Each row of a TSV as a dict, by file name. The header names the columns, in any order."""
    if not path.exists():
        return {}
    table = [cells for cells in csv.reader(text(path).splitlines(), delimiter="\t") if any(c.strip() for c in cells)]
    columns = OLD_COLUMNS
    if table and table[0][0].strip().casefold() == "file":
        columns = [c.strip().casefold() for c in table.pop(0)]
    found = {}
    for cells in table:
        row = dict(zip(columns, cells))
        link = LINK.match(row["file"].strip())
        found[link.group(1).replace('""', '"') if link else row["file"]] = row
    return found


def write_expected(path, results):
    """expected.tsv with a header, and each file name as a link that opens the PDF next to it."""
    # Not quoted as CSV: Excel reads a quoted formula as text, and the link would not work.
    lines = ["\t".join(["file", *FIELDS])] + [
        "\t".join([f'=HYPERLINK("{name.replace(chr(34), chr(34) * 2)}")', *(r.get(f, "") for f in FIELDS)])
        for name, r in sorted(results.items())
    ]
    path.write_text("\n".join(lines) + "\n")


def norm(value):
    return " ".join((value or "").split()).casefold()


def misses(got, want, fields):
    return [f"{f}: {got.get(f, '')!r} for {want[f]!r}" for f in fields if norm(got.get(f)) != norm(want[f])]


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
# Only the columns that expected.tsv has count: a column added later counts from then on.
fields = [f for f in FIELDS if f in next(iter(expected.values()))]
previous = rows(folder / "results.prev.tsv")
exact = dict.fromkeys(fields, 0)
close = dict.fromkeys(fields, 0.0)
worse = []
for name, want in sorted(expected.items()):
    got = results.get(name)
    if got is None:
        print(f"GONE {name}: in expected.tsv, but not in the folder")
        continue
    wrong = misses(got, want, fields)
    for f in fields:
        exact[f] += norm(got.get(f)) == norm(want[f])
        close[f] += difflib.SequenceMatcher(None, norm(got.get(f)), norm(want[f])).ratio()
    old = [f for f in fields if name in previous and f in previous[name]]
    if old and len(misses(got, want, old)) > len(misses(previous[name], want, old)):
        worse.append(name)
    error = f" {got['lines']}" if got.get("lines", "").startswith("ERROR") else ""
    print(f"{'ok  ' if not wrong else 'MISS'} {name} ({got.get('ms')} ms){error}" + "".join(f"\n       {m}" for m in wrong))
for name in sorted(set(results) - set(expected)):
    print(f"NEW  {name}: not in expected.tsv, so not counted")
n = sum(name in results for name in expected)
if n:
    print(f"\n{n} scans. Exact: " + ", ".join(f"{f} {exact[f]}/{n}" for f in fields))
    print("Similarity: " + ", ".join(f"{f} {close[f] / n:.1%}" for f in fields))
    print(f"Total exact: {sum(exact.values())}/{len(fields) * n}")
if previous:
    print("Worse than the run before: " + (", ".join(worse) if worse else "none"))
