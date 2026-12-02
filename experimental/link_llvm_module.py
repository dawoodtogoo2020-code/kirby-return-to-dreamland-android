"""Link DolRecomp's Android LLVM objects into a RecompCore game module."""
from argparse import ArgumentParser
from array import array
from bisect import bisect_left
from pathlib import Path
import os
import re
import subprocess
import sys
import tempfile


def make_dispatch(header, work):
    """Convert the generated linear dispatch into a direct instruction-address lookup."""
    source = header.read_text()
    starts = [int(s, 16) for s in re.findall(r"void func_([0-9A-F]{8})\(CPUState\* ctx\);", source)]
    if starts != sorted(set(starts)) or not 0 < len(starts) < 65536:
        raise ValueError("Unsupported function table")
    guards = re.findall(r"address >= (0x\w+)u && address < (0x\w+)u", source)
    bounds = [(int(lo, 16), int(hi, 16)) for lo, hi in guards]
    runs = re.findall(r"u32 offset = address - (0x\w+)u;\s*if \(offset < (0x\w+)u", source)
    bounds.extend((int(lo, 16), int(lo, 16) + int(span, 16)) for lo, span in runs)
    regions = []
    for lo, hi in sorted(bounds):
        if hi <= lo or (lo | hi) & 3 or (regions and lo < regions[-1][1]):
            raise ValueError("Bad address range in generated dispatcher")
        if regions and lo == regions[-1][1]:
            regions[-1] = (regions[-1][0], hi)
        else:
            regions.append((lo, hi))
    if not regions:
        raise ValueError("Generate with DOLRECOMP_DISPATCH_LOOKUP=linear")
    base = regions[0][0]
    words = (regions[-1][1] - base) // 4
    indices = array("H", [0]) * words
    function_count = 0
    for lo, hi in regions:
        first = bisect_left(starts, lo)
        limit = bisect_left(starts, hi)
        if first >= limit or starts[first] != lo:
            raise ValueError("Missing entry at start of code region")
        for index in range(first, limit):
            end = starts[index + 1] if index + 1 < limit else hi
            left = (starts[index] - base) // 4
            right = (end - base) // 4
            indices[left:right] = array("H", [index + 1]) * (right - left)
        function_count += limit - first
    if function_count != len(starts):
        raise ValueError("Incomplete code coverage")
    if sys.byteorder != "little":
        indices.byteswap()
    (work / "index.bin").write_bytes(indices.tobytes())
    (work / "index.S").write_text(
        '.section .rodata\n.balign 2\n.global kirby_lookup\n.hidden kirby_lookup\n'
        'kirby_lookup:\n.incbin "index.bin"\n.section .note.GNU-stack,"",%progbits\n')
    table = "".join(f"    func_{pc:08X},\n" for pc in starts)
    # The runtime generator reads these guards to calculate original Wii chunk hashes.
    guards = "".join(f"/* address >= 0x{lo:08X}u && address < 0x{hi:08X}u */\n" for lo, hi in regions)
    dispatch = f"""
extern const unsigned short kirby_lookup[];
static const DolRecompFunction functions[] = {{ 0,
{table}
}};
static inline DolRecompFunction dolrecomp_find_original(u32 address) {{
    const u32 delta = address - 0x{base:08X}u;
    if ((delta & 3u) || (delta >> 2) >= {words}u) return 0;
    return functions[kirby_lookup[delta >> 2]];
}}
"""
    start = source.index("static inline DolRecompFunction dolrecomp_find_original(u32 address)")
    end = source.index("static inline int dolrecomp_call_original", start)
    (work / "generated.h").write_text(source[:start] + guards + dispatch + source[end:])


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("generated", type=Path, help="SUKE01_generated from the LLVM backend")
    parser.add_argument("dol", type=Path, help="original retail US main.dol")
    parser.add_argument("output", type=Path, help="new game module path")
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--runtime", type=Path, required=True, help="RecompCore source checkout")
    args = parser.parse_args()
    generated = args.generated.resolve()
    template = args.runtime.resolve() / "module-template"
    gx = args.runtime.resolve() / "GXRuntime"
    ndkbin = next((args.ndk / "toolchains/llvm/prebuilt").glob("*/bin")).resolve()
    compiler = ndkbin / "aarch64-linux-android24-clang"
    output = args.output.resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        parser.error("choose a new output file")
    objects = [generated / line.removeprefix("// object: ") for line in
               (generated / "SUKE01.c").read_text().splitlines() if line.startswith("// object: ")]
    if not objects or not all(path.is_file() for path in objects):
        parser.error("the LLVM object manifest is incomplete")
    with tempfile.TemporaryDirectory(prefix="kirby-llvm-", dir=output.parent) as tmp:
        work = Path(tmp)
        def run(*args):
            subprocess.run(list(args), cwd=work, check=True)
        make_dispatch(generated / "SUKE01.h", work)
        run(sys.executable, template / "gen_module_tables.py", "generated.h",
            generated / "SUKE01_smc.txt", args.dol.resolve(), "module_tables.inc")
        (work / "marker.c").write_text(
            '__attribute__((visibility("default"))) const unsigned kirby_llvm_region_query_v1 = 1;\n')
        exports = (template / "module.exports").read_text().replace(
            "staticrecomp_get_module;", "staticrecomp_get_module;\n    kirby_llvm_region_query_v1;")
        (work / "module.exports").write_text(exports)
        flags = ["-O2", "-fPIC", "-fvisibility=hidden", "-ffp-contract=off", "-fno-fast-math", "-c"]
        run(compiler, *flags, '-DMODULE_GAME_ID="SUKE01"', '-DDOLRECOMP_CPU_HEADER="core/cpu.h"',
            "-I.", "-I" + str(args.runtime.resolve() / "GXRuntime/include"),
            "-I" + str(args.runtime.resolve() / "Source/Core/Core/PowerPC/StaticRecomp"),
            template / "module_export.c", "-o", "export.o")
        cpu_objects = []
        for name in ("cpu", "cpu_exception", "cpu_interpreter", "cpu_interpreter_table",
                     "cpu_interpreter_float", "cpu_interpreter_integer"):
            obj = name + ".o"
            run(compiler, *flags, "-I" + str(gx / "include"), gx / f"src/core/{name}.c", "-o", obj)
            cpu_objects.append(obj)
        # Bridge DolRecomp's region query to the host's verified-chunk guard.
        (work / "region.c").write_text('''#include "core/cpu.h"
bool ppc_native_region_available(CPUState* cpu, u32 start, u32 end)
{
    if (!cpu || !cpu->host_call) return true;
    const u32 addr = cpu->external_addr, value = cpu->external_value;
    const u8 rid = cpu->external_rid;
    cpu->external_addr = start;
    cpu->external_value = end;
    cpu->external_rid = 0xfe;
    bool blocked = cpu->host_call(cpu, 0xfffffffcu);
    bool handled = cpu->external_rid == 0xff;
    cpu->external_addr = addr;
    cpu->external_value = value;
    cpu->external_rid = rid;
    return handled && !blocked;
}
''')
        run(compiler, *flags, "-I" + str(gx / "include"), "region.c", "-o", "region.o")
        run(compiler, *flags, "marker.c", "-o", "marker.o")
        run(compiler, "-c", "index.S", "-o", "index.o")
        run(compiler, "-shared", "-Wl,-z,defs,-z,max-page-size=16384", "-Wl,--build-id=sha1",
            "-Wl,--version-script=module.exports", "-o", "game.so", "export.o", *cpu_objects,
            "region.o", "marker.o", "index.o", *objects, "-lm")
        run(ndkbin / "llvm-strip", "--strip-unneeded", "game.so")
        os.link(work / "game.so", output)


if __name__ == "__main__":
    main()
