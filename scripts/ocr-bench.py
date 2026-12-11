"""Compares results.tsv with expected.tsv in the folder of scripts/ocr-bench.sh, and prints a score."""
import difflib
import sys
from pathlib import Path

FIELDS = ["composer", "title", "part"]


def rows(path):
    return {
        cells[0]: (cells + [""] * 6)[1:6]
        for cells in (line.split("\t") for line in path.read_text().splitlines() if line.strip())
    }


def norm(text):
    return " ".join(text.split()).casefold()


folder = Path(sys.argv[1])
results = rows(folder / "results.tsv")
expected_path = folder / "expected.tsv"
if not expected_path.exists():
    expected_path.write_text("".join(f"{name}\t" + "\t".join(r[:3]) + "\n" for name, r in sorted(results.items())))
    print(f"Wrote {expected_path} from what OCR reads now. Correct it to what each page says, then run again.")
    sys.exit(0)
expected = rows(expected_path)
exact = [0, 0, 0]
close = [0.0, 0.0, 0.0]
for name, want in sorted(expected.items()):
    got = results.get(name, [""] * 5)
    misses = []
    for i, field in enumerate(FIELDS):
        a, b = norm(got[i]), norm(want[i])
        exact[i] += a == b
        close[i] += difflib.SequenceMatcher(None, a, b).ratio()
        if a != b:
            misses.append(f"{field}: {got[i]!r} for {want[i]!r}")
    print(f"{'ok  ' if not misses else 'MISS'} {name} ({got[3]} ms)" + "".join(f"\n       {m}" for m in misses))
n = len(expected)
print(f"\n{n} scans. Exact: " + ", ".join(f"{f} {exact[i]}/{n}" for i, f in enumerate(FIELDS)))
print("Letters right: " + ", ".join(f"{f} {close[i] / n:.1%}" for i, f in enumerate(FIELDS)))
print(f"Total exact: {sum(exact)}/{3 * n}")
