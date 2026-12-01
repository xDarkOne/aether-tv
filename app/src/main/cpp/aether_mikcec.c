/*
 * Minimal zero-dependency aarch64 JNI helper for Hisense/MediaTek /dev/mik!cec.
 * Sends a 0-payload CEC message (such as OP 0x71 <GiveAudioStatus> to LA 5)
 * so ARC soundbars like Samsung HW-T650 reply with OP 0x7A <ReportAudioStatus>.
 */
static inline long raw_sc4(long nr, long a0, long a1, long a2, long a3) {
    register long x8 __asm__("x8") = nr;
    register long x0 __asm__("x0") = a0;
    register long x1 __asm__("x1") = a1;
    register long x2 __asm__("x2") = a2;
    register long x3 __asm__("x3") = a3;
    __asm__ volatile("svc #0"
                     : "+r"(x0)
                     : "r"(x1), "r"(x2), "r"(x3), "r"(x8)
                     : "memory");
    return x0;
}

struct mik_ioctl_wrap {
    unsigned long len;
    void *ptr;
};

__attribute__((visibility("default")))
int Java_dev_xdark_aethertv_vidda_MikCecBridge_nativeSendMsg(
    void *env,
    void *cls,
    int dst,
    int opcode
) {
    (void)env;
    (void)cls;

    /* openat(AT_FDCWD=-100, "/dev/mik!cec", O_RDWR=2, 0) */
    long fd = raw_sc4(56, -100, (long)"/dev/mik!cec", 2, 0);
    if (fd < 0) return (int)fd;

    unsigned int handle = 0;
    struct mik_ioctl_wrap w1 = { 4UL, &handle };
    long r1 = raw_sc4(29, fd, 0xc0042708UL, (long)&w1, 0);
    if (r1 < 0) {
        raw_sc4(57, fd, 0, 0, 0);
        return (int)r1;
    }

    unsigned char req[36];
    for (int i = 0; i < 36; i++) req[i] = 0;
    *(unsigned int *)(req + 0) = handle;
    *(unsigned int *)(req + 4) = 0U; /* src = TV (LA 0) */
    *(unsigned int *)(req + 8) = (unsigned int)(dst & 0x0F);
    *(unsigned int *)(req + 12) = (unsigned int)(opcode & 0xFF);
    req[30] = 0; /* payload length = 0 */

    struct mik_ioctl_wrap w2 = { 36UL, req };
    long r2 = raw_sc4(29, fd, 0xc0242704UL, (long)&w2, 0);
    unsigned int status = *(unsigned int *)(req + 32);

    raw_sc4(57, fd, 0, 0, 0);
    return (r2 < 0) ? (int)r2 : (int)status;
}
