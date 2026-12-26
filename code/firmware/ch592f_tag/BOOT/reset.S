/* Only the reset vector occupies the first sector. */
.section .init,"ax",@progbits
.global _start
.align 2
_start:
    j 0x50000
