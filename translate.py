"""Translate the main executable from an extracted Kirby Wii DATA partition."""
import argparse
from pathlib import Path
import subprocess
import tempfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("partition", type=Path, help="directory containing sys/boot.bin and sys/main.dol")
parser.add_argument("output", type=Path, help="new directory for generated C")
args = parser.parse_args()
tools = Path(__file__).resolve().parent / "tools"
sys_dir = args.partition.resolve() / "sys"
with (sys_dir / "boot.bin").open("rb") as stream:
    header = stream.read(0x20)
if header[:6] not in (b"SUKE01", b"SUKP01", b"SUKJ01", b"SUKK01") or header[0x18:0x1c] != bytes.fromhex("5d1c9ea3"):
    parser.error("expected a Kirby's Return to Dream Land Wii data partition")
title = header[:6].decode("ascii")
dol = sys_dir / "main.dol"
if not dol.is_file():
    parser.error("sys/main.dol is missing")
output = args.output.resolve()
if output.exists():
    parser.error("choose a new output directory")
with tempfile.TemporaryDirectory(dir=output.parent) as staging:
    work = Path(staging) / "translation"
    subprocess.run([tools / "dolrecomp", "--cpu", "broadway", dol, title, work], cwd=tools, check=True)
    generated = work / (title + "_generated") / (title + ".h")
    if not generated.is_file() or "#define DOLRECOMP_CPU_BROADWAY 1" not in generated.read_text():
        raise RuntimeError("translator did not generate the expected Wii Broadway output")
    work.rename(output)
