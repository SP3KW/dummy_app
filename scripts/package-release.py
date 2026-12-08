"""Package the full database installer independently of the application build."""
import re
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

root = Path(__file__).resolve().parents[1]
release = (root / "conf/release.txt").read_bytes()
if not re.fullmatch(rb"[0-9]{1,6}(\.[0-9]{1,6}){2}(\r?\n)?", release):
    raise ValueError("Invalid conf/release.txt")

out = root / "target" / ("devops-lab-" + release.decode().strip() + "-database.zip")
out.parent.mkdir(exist_ok=True)
files = [root / "README.md", root / "conf/release.txt"]
files.extend(sorted((root / "database").glob("*")))
with ZipFile(out, "w", ZIP_DEFLATED) as archive:
    for path in files:
        archive.writestr(path.relative_to(root).as_posix(), path.read_bytes().replace(b"\r\n", b"\n"))
with ZipFile(out) as archive:
    if archive.testzip() is not None:
        raise ValueError("Damaged database archive")
print(out)
