"""Optional CPU smoke test for the release bytes. Requires the build's .elf symbols and unicorn 2.1.4.
The emulator models normal RV32 instructions, memory, timer requests and register writes only.
No RF link, crystal, electrical output, real Flash writes or acoustic response are implied.
"""
import json
import struct
import sys
from pathlib import Path
from intelhex import IntelHex
from elftools.elf.elffile import ELFFile
from unicorn import Uc, UcError, UC_ARCH_RISCV, UC_MODE_RISCV32, UC_HOOK_CODE
from unicorn.riscv_const import UC_RISCV_REG_RA, UC_RISCV_REG_SP, UC_RISCV_REG_GP, UC_RISCV_REG_A0, UC_RISCV_REG_PC
ROOT = Path(__file__).resolve().parents[1]
DIST, BUILD = ROOT / 'dist', ROOT / '.build'
INFO = json.loads((DIST / 'ota/firmware.json').read_bytes())
VER = INFO['versionCode']
USB = IntelHex(str(DIST / ('HuangTag_R11_USB_' + INFO['versionName'] + '.hex')))
FLASH = USB.tobinstr(start=0, size=0x70000)
PKG = (DIST / 'ota' / INFO['url']).read_bytes()
SCRATCH = 0x20000400
RETURN = 0x7f000
PWM = 0x40005000


class Cpu:
    def __init__(self, target, flash):
        d = BUILD / target
        with (d / 'out.elf').open('rb') as f:
            elf = ELFFile(f)
            self.s = {item.name: item['st_value'] for item in elf.get_section_by_name('.symtab').iter_symbols()}
            for segment in elf.iter_segments():
                if segment['p_type'] != 'PT_LOAD':
                    continue
                pos = segment['p_paddr']
                assert flash[pos:pos + segment['p_filesz']] == segment.data(), 'Rebuild before testing'
        self.uc = Uc(UC_ARCH_RISCV, UC_MODE_RISCV32)
        self.uc.mem_map(0, 0x80000)
        self.uc.mem_map(0x20000000, 0x7000)
        self.uc.mem_map(0x40000000, 0x10000)
        self.uc.mem_write(0, bytes(flash))
        # Replicate the WCH linker startup copy and zeroed SRAM before invoking C functions.
        for lma, start, end in [('_highcode_lma', '_highcode_vma_start', '_highcode_vma_end'),
                                 ('_data_lma', '_data_vma', '_edata')]:
            self.uc.mem_write(self.s[start], bytes(self.uc.mem_read(self.s[lma], self.s[end] - self.s[start])))
        self.uc.reg_write(UC_RISCV_REG_GP, self.s['__global_pointer$'])
        self.uc.reg_write(UC_RISCV_REG_SP, self.s['_eusrstack'])
        self.stack_bottom = self.s['_eusrstack'] - self.s['__stack_size']
        self.canary = b'\xa7' * 32
        self.uc.mem_write(self.stack_bottom, self.canary)
        self.events = []
        self.tx_powers = []
        self.tx_status = 0

    def call(self, symbol, *args):
        for i, arg in enumerate(args):
            self.uc.reg_write(UC_RISCV_REG_A0+i, arg)
        self.uc.reg_write(UC_RISCV_REG_RA, RETURN)
        try:
            self.uc.emu_start(self.s[symbol], RETURN, timeout=8_000_000)
        except UcError as exc:
            raise RuntimeError((symbol, hex(self.uc.reg_read(UC_RISCV_REG_PC)))) from exc
        assert self.uc.reg_read(UC_RISCV_REG_PC) == RETURN, symbol
        assert self.uc.reg_read(UC_RISCV_REG_SP) == self.s['_eusrstack'], symbol
        assert self.uc.mem_read(self.stack_bottom, len(self.canary)) == self.canary, 'stack overflow'
        return self.uc.reg_read(UC_RISCV_REG_A0)

    def read(self, addr, size):
        return int.from_bytes(self.uc.mem_read(addr, size), 'little')

    def ble_fixture(self):
        # WCH ROM jump table, definitions from CH59xBLE_ROM.h. Only emulate external BLE/TMOS actions.
        for num in (6, 7, 9, 10, 27, 65, 66, 80):
            address = self.read(0x10034+4*num, 4)
            assert 0x10000 <= address < 0x40000 or 0x20000000 <= address < 0x20002000
            if 0x20000000 <= address < 0x20002000:
                # BLE RAM stubs are copied by CH59x_BLEInit on silicon; place a valid `ret` so TCG decodes cleanly.
                self.uc.mem_write(address, b'\x67\x80\x00\x00')
            self.uc.hook_add(UC_HOOK_CODE, self.ble_call, num, address, address)

    def ble_call(self, uc, pc, size, num):
        a, b, c = [uc.reg_read(UC_RISCV_REG_A0+i) for i in range(3)]
        if num == 6:
            uc.mem_write(a, bytes(uc.mem_read(b, c)))
        if num in (7, 9):
            self.events.append((b, c if num == 9 else 0))
        if num == 27:
            self.tx_powers.append(a & 0xFF)
        uc.reg_write(UC_RISCV_REG_A0, self.tx_status if num == 27 else int(num == 9))
        uc.reg_write(UC_RISCV_REG_PC, uc.reg_read(UC_RISCV_REG_RA))

    def write_buzzer(self, data):
        self.uc.mem_write(SCRATCH, data)
        # Attribute 2 in the production FF10 table. This passes the real ATT value to the same callback.
        return self.call('tag_write_attr_cb', 1, self.s['s_tag_attr_tbl'] + 2*16, SCRATCH, len(data), 0, 0x12)

    def write_alias(self, data):
        self.uc.mem_write(SCRATCH, data)
        # Attribute 9 in the production FF10 table (0xFF14 alias characteristic value).
        return self.call('tag_write_attr_cb', 1, self.s['s_tag_attr_tbl'] + 9*16, SCRATCH, len(data), 0, 0x12)

    def read_alias(self):
        # Use SCRATCH+64 for pValue and SCRATCH+96 for pLen (uint16_t).
        self.uc.mem_write(SCRATCH + 96, b'\x00\x00')
        st = self.call('tag_read_attr_cb', 1, self.s['s_tag_attr_tbl'] + 9*16, SCRATCH + 64, SCRATCH + 96, 0, 20, 0x0A)
        assert st == 0, st
        n = self.read(SCRATCH + 96, 2)
        return bytes(self.uc.mem_read(SCRATCH + 64, n))


def check_sound(slot, release):
    cpu = Cpu(f'v{VER}-{slot:05x}', release)
    cpu.ble_fixture()
    cpu.uc.mem_write(cpu.s['s_cbs'], struct.pack('<I',cpu.s['profile']))
    cpu.uc.mem_write(cpu.s['link'], b'\x01\x00')
    cpu.call('Buzzer_Init')
    assert not cpu.read(PWM, 1)
    assert cpu.write_buzzer(bytes.fromhex('0603a00f')) == 0
    assert cpu.events.pop() == (2, 0)
    assert cpu.read(cpu.s['s_telem_val']+3, 1) == 6
    total = 0
    onsets = []
    for _ in range(40):
        assert cpu.call('process', 1, 2) == 0
        ev, delay = cpu.events.pop()
        active = cpu.read(PWM, 1) & 1
        if ev == 32:
            assert not active
            break
        assert ev == 2
        if active:
            assert cpu.read(0x400010a0, 4) & 0x1000
            assert cpu.read(PWM+1, 1) & 1 == 0
            assert cpu.read(PWM+3, 1) == 60
            assert cpu.read(PWM+4, 2) == 4
            assert cpu.read(PWM+0x14, 4) == 250
            assert delay == 128
            onsets.append(total)
        total += delay * .625
    assert onsets == [0, 170, 340, 1070, 1240, 1410, 2140, 2310, 2480]
    assert total == 2560
    assert cpu.read(cpu.s['s_telem_val']+3, 1) == 0
    assert cpu.read(cpu.s['s_telem_val']+6, 1) == VER >> 8
    assert cpu.read(cpu.s['s_telem_val']+7, 1) == VER & 255
    for packet in ('07', '060100', '06030100', '0603ffff'):
        assert cpu.write_buzzer(bytes.fromhex(packet)) != 0
    for disconnect in [False, True]:
        assert cpu.write_buzzer(bytes.fromhex('0603a00f')) == 0
        cpu.call('process', 1, 2)
        assert cpu.read(PWM, 1) & 1
        if disconnect:
            cpu.call('state', 3, 0)  # GAPROLE_WAITING
        else:
            assert cpu.write_buzzer(bytes.fromhex('0001a00f')) == 0
        assert not cpu.read(PWM, 1) & 1
        assert cpu.read(0x400010ac, 4) == 0x1000
        assert cpu.call('Buzzer_GetMode') == 0
    print('PASS RISC-V FF11 -> TMOS -> PA12/PWM4 -> FF12, stop, disconnect: slot', hex(slot))
    # Verify 0xFF14 hardware alias write ("钥匙") -> ScanRsp 0x16 Service Data + TMOS SAVE_ALIAS (150ms) + readback.
    key_payload = b'\x00' + '钥匙'.encode('utf-8')
    assert cpu.write_alias(key_payload) == 0
    assert cpu.read_alias() == key_payload
    assert cpu.read(cpu.s['rsp_len'], 1) == 11 + len('钥匙'.encode('utf-8'))
    rsp_bytes = bytes(cpu.uc.mem_read(cpu.s['rsp'], 11 + len('钥匙'.encode('utf-8'))))
    assert rsp_bytes[6:11] == bytes([4 + 6, 0x16, 0x10, 0xFF, 0x00])
    assert rsp_bytes[11:] == '钥匙'.encode('utf-8')
    assert any(ev == 0x40 and d == 240 for ev, d in cpu.events)
    # Clearing name still emits 11-byte ScanRsp with 0x16 [cat=0] so peer phones clear stale cached aliases.
    assert cpu.write_alias(b'\x00') == 0
    assert cpu.read_alias() == b'\x00'
    assert cpu.read(cpu.s['rsp_len'], 1) == 11
    cleared_rsp = bytes(cpu.uc.mem_read(cpu.s['rsp'], 11))
    assert cleared_rsp[6:11] == bytes([4, 0x16, 0x10, 0xFF, 0x00])
    assert cpu.write_alias(b'\x05abc') != 0
    assert cpu.write_alias(b'\x00' + b'A' * 19) != 0
    print('PASS RISC-V FF14 hardware alias sync + clear broadcast + ScanRsp 0x16: slot', hex(slot))
    # Verify adaptive +4 dBm <-> 0 dBm TX power hysteresis (link is INVALID_CONNHANDLE after disconnect above).
    assert cpu.read(cpu.s['adv'] + 24, 1) == (256 - 55)
    cpu.tx_powers.clear()
    cpu.uc.mem_write(cpu.s['link'], b'\x01\x00')
    cpu.call('select_advertising_power', 2650)
    cpu.uc.mem_write(cpu.s['link'], b'\xff\xff')
    cpu.call('select_advertising_power', 2800)
    assert not cpu.tx_powers and cpu.read(cpu.s['adv'] + 24, 1) == (256 - 55)
    # A rejected ROM call must not change the phone's 1 m calibration reference.
    cpu.tx_status = 1
    cpu.call('select_advertising_power', 2799)
    assert cpu.tx_powers == [0x15] and cpu.read(cpu.s['adv'] + 24, 1) == (256 - 55)
    cpu.tx_status = 0
    cpu.tx_powers.clear()
    cpu.call('select_advertising_power', 2799)
    assert cpu.tx_powers == [0x15] and cpu.read(cpu.s['adv'] + 24, 1) == (256 - 59)
    cpu.call('select_advertising_power', 2850)
    cpu.call('select_advertising_power', 2899)
    assert cpu.tx_powers == [0x15] and cpu.read(cpu.s['adv'] + 24, 1) == (256 - 59)
    cpu.call('select_advertising_power', 2900)
    assert cpu.tx_powers == [0x15, 0x3B] and cpu.read(cpu.s['adv'] + 24, 1) == (256 - 55)
    print('PASS RISC-V adaptive +4 dBm / 0 dBm TX power hysteresis: slot', hex(slot))


def selector(release, expected):
    cpu = Cpu('boot', release)
    cpu.call('ht_select', SCRATCH, 1)
    slot, version, confirmed = struct.unpack('<IIB', cpu.uc.mem_read(SCRATCH, 9))
    assert (slot, version, confirmed) == expected, (slot, version, confirmed)
    print('PASS RISC-V signed boot choice', hex(slot), version, confirmed)


if __name__ == '__main__':
    if not __debug__:
        raise SystemExit('Run without -O')
    selector(FLASH, (0x1000, VER, 1))
    check_sound(0x1000, FLASH)
    secondary = bytearray(FLASH)
    off_b = 128 + struct.unpack_from('<I', PKG, 12)[0]
    hdr, img = PKG[off_b:off_b+128], PKG[off_b+128:]
    secondary[0x40000:0x40000+len(img)] = img
    secondary[0x4e000:0x4e080] = hdr
    secondary[0x1000] ^= 1  # simulate an invalid A image, B is the only valid trial
    selector(secondary, (0x40000, VER, 0))
    check_sound(0x40000, secondary)
    secondary[0x40000] ^= 1
    selector(secondary, (0, 0, 0))

