"""Build a Kirby ARM64 Android module from a translated Wii DATA partition."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from urllib.request import urlopen

# Match the RecompCore vendor revision pinned by ModernGekko a2e4e2b0.
REV = "cf8ceb81b47d6172164cd0572f57aa7624719f33"
BASE = f"https://raw.githubusercontent.com/ExpansionPak/RecompCore/{REV}"
SOURCES = {
    "module-template": ["CMakeLists.txt", "module.exports", "module_export.c", "gen_module_tables.py"],
    "GXRuntime/include/core": ["types.h", "cpu.h"],
    "GXRuntime/src/core": ["cpu.c", "cpu_exception.c", "cpu_interpreter.c", "cpu_interpreter_private.h",
                           "cpu_interpreter_table.c", "cpu_interpreter_float.c", "cpu_interpreter_integer.c"],
    "Source/Core/Core/PowerPC/StaticRecomp": ["StaticRecompABI.h"],
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("partition", type=Path, help="extracted DATA with sys/boot.bin and sys/main.dol")
    parser.add_argument("generated", type=Path, help="translated directory containing the title header and chunks")
    parser.add_argument("output", type=Path, help="destination shared library")
    parser.add_argument("--ndk", type=Path, default=os.getenv("ANDROID_NDK_HOME"))
    parser.add_argument("--jobs", type=int, default=min(8, os.cpu_count() or 1))
    parser.add_argument("--optimization", choices=["0", "1", "2", "3"], default="2")
    parser.add_argument("--symbols", type=Path, help="save a companion ELF symbol table for profiling")
    parser.add_argument("--test-serial", help="run the USA retail module probe on this ADB device")
    parser.add_argument("--adb-port", default="5037")
    args = parser.parse_args()
    if not args.ndk:
        parser.error("set ANDROID_NDK_HOME or pass --ndk")
    with (args.partition / "sys/boot.bin").open("rb") as boot:
        title = boot.read(6).decode("ascii")
    if title not in ("SUKE01", "SUKJ01", "SUKP01", "SUKK01"):
        parser.error("expected a Kirby Wii DATA partition")
    if args.test_serial and title != "SUKE01":
        parser.error("the OSGetStackPointer test currently supports SUKE01")
    if args.output.exists():
        parser.error("output already exists")
    if args.symbols and (args.symbols.exists() or args.symbols.resolve() == args.output.resolve()):
        parser.error("choose a separate new symbol output")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="kirby-module-", dir=args.output.parent) as temp:
        work = Path(temp).resolve()
        def fetch(name):
            destination = work / name
            destination.parent.mkdir(parents=True, exist_ok=True)
            with urlopen(f"{BASE}/{name}", timeout=60) as source, destination.open("wb") as target:
                shutil.copyfileobj(source, target)
        files = [f"{folder}/{name}" for folder, names in SOURCES.items() for name in names]
        with ThreadPoolExecutor(max_workers=6) as pool:
            list(pool.map(fetch, files))
        generated = work / "generated"
        generated.mkdir()
        source = args.generated.resolve()
        for name, target in {
            "generated.h": source / f"{title}.h",
            f"{title}.h": source / f"{title}.h",
            "generated_smc.txt": source / f"{title}_smc.txt",
            "main.dol": args.partition.resolve() / "sys/main.dol",
            "chunks": source / "chunks",
        }.items():
            if not target.exists():
                parser.error(f"missing {target}")
            (generated / name).symlink_to(target)
        build = work / "build"
        subprocess.run(["cmake", "-S", work / "module-template", "-B", build, "-G", "Ninja",
                        f"-DCMAKE_TOOLCHAIN_FILE={args.ndk.resolve()}/build/cmake/android.toolchain.cmake",
                        "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-24",
                        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_C_FLAGS_RELEASE=-DNDEBUG -g0",
                        "-DRECOMPCORE_MODULE_ENABLE_IPO=OFF", f"-DRECOMPCORE_MODULE_OPT_LEVEL={args.optimization}",
                        f"-DGAME_ID={title}", f"-DGENERATED_DIR={generated}"], check=True)
        subprocess.run(["cmake", "--build", build, "-j", str(args.jobs)], check=True)
        library = build / f"g{title}_recomp.so"
        ndk_bin = next((args.ndk / "toolchains/llvm/prebuilt").glob("*/bin"))
        if args.symbols:
            symbols = work / "module.symbols"
            subprocess.run([ndk_bin / "llvm-objcopy", "--only-keep-debug", library, symbols], check=True)
            args.symbols.parent.mkdir(parents=True, exist_ok=True)
            # A symbol file is small, and the selected destination can be on another volume.
            with symbols.open("rb") as src, args.symbols.open("xb") as dst:
                shutil.copyfileobj(src, dst)
        subprocess.run([ndk_bin / "llvm-strip", "--strip-unneeded", library], check=True)
        # Retain the completed binary even if the optional wireless ADB test disconnects.
        os.link(library, args.output)
        print(args.output.resolve(), flush=True)
        if args.test_serial:
            probe = work / "module-smoke"
            subprocess.run([ndk_bin / "aarch64-linux-android24-clang",
                            "-I", work / "GXRuntime/include",
                            "-I", work / "Source/Core/Core/PowerPC/StaticRecomp",
                            Path(__file__).with_name("module_smoke.c"), "-ldl", "-o", probe], check=True)
            adb = ["adb", "-P", args.adb_port, "-s", args.test_serial]
            remote = subprocess.check_output(adb + ["shell", "mktemp", "-d",
                                             "/data/local/tmp/kirby-smoke.XXXXXXXX"], text=True).strip()
            try:
                subprocess.run(adb + ["push", library, probe, remote + "/"], check=True)
                subprocess.run(adb + ["shell", f"{remote}/{probe.name}", f"{remote}/{library.name}"], check=True)
            finally:
                subprocess.run(adb + ["shell", "rm", "-rf", remote], check=True)

if __name__ == "__main__":
    main()
