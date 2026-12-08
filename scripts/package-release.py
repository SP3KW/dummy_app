"""Build the full Rocky distribution from this checkout and its Maven WAR."""
import re
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

root = Path(__file__).resolve().parents[1]
war = root / "target/dummy-app.war"
release = (root / "conf/release.txt").read_bytes()
if not re.fullmatch(rb"[0-9]{1,6}(\.[0-9]{1,6}){2}(\r?\n)?", release):
    raise ValueError("Invalid conf/release.txt")
with ZipFile(war) as archive:
    embedded = archive.read("WEB-INF/classes/release.txt")
if embedded != release:
    raise ValueError("WAR and checkout have different release files")

name = "devops-lab-" + release.decode().strip() + "-rocky.zip"
files = [root / "README.md", root / "DEVOPS-LAB.md"]
for folder in ("database", "deploy"):
    files.extend(sorted(p for p in (root / folder).rglob("*") if p.is_file()))
out = root / "target" / name
with ZipFile(out, "w", ZIP_DEFLATED) as archive:
    for path in files:
        archive.writestr(path.relative_to(root).as_posix(), path.read_bytes().replace(b"\r\n", b"\n"))
    archive.writestr("conf/release.txt", release)
    archive.write(war, "target/dummy-app.war")
with ZipFile(out) as archive:
    if archive.testzip() is not None:
        raise ValueError("Damaged release archive")
print(out)
