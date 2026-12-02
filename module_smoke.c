// Exercise retail SUKE01 functions from the symbol map on an Android ARM64 host.
#include <arpa/inet.h>
#include <dlfcn.h>
#include <inttypes.h>
#include <stdio.h>
#include <string.h>
#include "StaticRecompABI.h"

static int call(const StaticRecompModuleDesc *module, CPUState *state, u32 address)
{
    state->downcount = 0;
    return module->dispatch(state, address) == 1 && state->pc == state->lr && !state->exception;
}

static int test_vector_add(const StaticRecompModuleDesc *module, CPUState *state)
{
    // Wii PSVECAdd adds three binary32 values. Exercise cached MEM1, MEM2 and uncached MEM1.
    u32 mem1[6] = {htonl(0x3f800000), htonl(0xc0200000), htonl(0x40800000)};
    u32 mem2[3] = {htonl(0x40000000), htonl(0x3f000000), htonl(0xc0800000)};
    state->ram = (u8 *)mem1;
    state->ram_size = sizeof(mem1);
    state->exram = (u8 *)mem2;
    state->exram_size = sizeof(mem2);
    state->msr = PPC_MSR_FP;
    state->hid2 = PPC_HID2_LSQE | PPC_HID2_PSE;
    state->gpr[3] = 0x80000000;
    state->gpr[4] = 0x90000000;
    state->gpr[5] = 0xc000000c;
    return call(module, state, 0x80031710) &&
           ntohl(mem1[3]) == 0x40400000 && ntohl(mem1[4]) == 0xc0000000 && mem1[5] == 0;
}

int main(int argc, char **argv)
{
    if (argc != 2)
        return 2;
    void *library = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    if (!library) {
        fprintf(stderr, "%s\n", dlerror());
        return 1;
    }
    StaticRecompGetModuleFn get_module = (StaticRecompGetModuleFn)dlsym(library, STATICRECOMP_GET_MODULE_SYMBOL);
    if (!get_module)
        return 1;
    const StaticRecompModuleDesc *module = get_module();
    if (!module || module->abi_version != STATICRECOMP_ABI_VERSION ||
        module->cpu_abi_version != GXRUNTIME_CPU_ABI_VERSION ||
        module->cpu_state_size != sizeof(CPUState) || memcmp(module->game_id, "SUKE01", 7) ||
        module->entry_point != 0x80006310 || !module->dispatch ||
        module->num_chunk_ranges != 450 || !module->chunk_hashes)
        return 1;
    CPUState state = {0};
    state.gpr[1] = 0x81654320;
    state.lr = 0x81234560;
    if (!call(module, &state, 0x8001D6D0) || state.gpr[3] != state.gpr[1])
        return 1;
    printf("%s module ABI %" PRIu32 ", CPU ABI %" PRIu32 ", %" PRIu32
           " chunks, OSGetStackPointer r3=%08" PRIx32 " pc=%08" PRIx32 "\n",
           module->game_id, module->abi_version, module->cpu_abi_version,
           module->num_chunk_ranges, state.gpr[3], state.pc);
    state.timebase = UINT64_C(0x123456789abcdef0);
    if (!call(module, &state, 0x80025d00) || state.gpr[3] != 0x9abcdef0)
        return 1;
    if (!test_vector_add(module, &state))
        return 1;
    puts("OSGetTick passed; PSVECAdd returned (3, -2, 0) across MEM1/MEM2.");
    return dlclose(library) == 0 ? 0 : 1;
}
