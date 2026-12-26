/* Test-only host transport. The Android unit test drives the actual C protocol one
 * write / read at a time. Each '?' simulates one ATT read and one TMOS erase tick.
 * No command executes firmware or talks to a real device. */
#define main standalone_iap_suite
#include "test_iap.c"
#undef main

int main(int argc, char **argv) {
    assert(argc == 2);
    FILE *f = fopen(argv[1], "rb");
    assert(f && fread(initial, 1, sizeof initial, f) == sizeof initial);
    fclose(f);
    memcpy(flash, initial, sizeof flash);
    const HtSlot current = ht_select(false);
    assert(current.confirmed && current.version >= 256);
    expected = current.base == HT_SLOT_A ? HT_SLOT_B : HT_SLOT_A;
    ht_begin(&s, current);
    char line[1024];
    while (fgets(line, sizeof line, stdin)) {
        if (line[0] == '?') {
            uint8_t a[HT_REPLY];
            ht_reply(&s, a);
            for (unsigned i=0; i<sizeof a; ++i) printf("%02x", a[i]);
            putchar('\n');
            fflush(stdout);
            if (s.eraseLeft) ht_erase_next(&s);
        } else if (line[0] == '!') {
            assert(ht_committed(&s));
            assert(!memcmp(flash, initial, expected));
            const uint32_t end = HT_META(expected)+HT_BLOCK;
            assert(!memcmp(flash+end, initial+end, FLASH_SIZE-end));
            assert(ht_select(false).base == current.base);
            const HtSlot slot = ht_select(true);
            assert(slot.base == expected && !slot.confirmed);
            assert(ht_mark(slot.base, false));
            assert(ht_mark(slot.base, true));
            assert(ht_select(false).base == expected);
            printf("OK %u\n", (unsigned)slot.version);
            return 0;
        } else {
            uint8_t packet[HT_CHUNK+4];
            size_t n = strcspn(line, "\r\n");
            assert(n && !(n%2) && n <= sizeof(packet)*2);
            for (size_t i=0; i<n/2; ++i) {
                unsigned v;
                assert(sscanf(line + i*2, "%2x", &v) == 1);
                packet[i] = (uint8_t)v;
            }
            ht_frame(&s, packet, (uint16_t)(n/2));
        }
    }
    return 2;
}
