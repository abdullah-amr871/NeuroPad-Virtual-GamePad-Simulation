/*
 * fake_pad.c - a simulated Bluetooth controller for testing NeuroPad without hardware.
 *
 * Android's Bluetooth stack hands every Bluetooth controller to the kernel through
 * /dev/uhid. This program does the same with a made-up controller, so the kernel's own
 * drivers (hid-nintendo, hid-sony / hid-playstation, hid-generic) bind to it as they
 * would to a real pad. It prints every rumble report the "pad" receives.
 *
 *   fake_pad procon    Nintendo Switch Pro Controller (GameSir "Switch mode", red light)
 *   fake_pad ds4       Sony DualShock 4 (GameSir "DS4 mode", blue light, older firmware)
 *   fake_pad generic   a pad without rumble outputs (GameSir "Android mode", yellow light)
 *
 * An optional second argument sets the time between input reports in ms (default 15).
 *
 * It simulates the host side only: it says nothing about how a particular GameSir firmware
 * behaves over the air. Works on any Linux with uhid, and as the shell user on Android.
 *
 *   zig cc -target x86_64-linux-musl -static -O2 -o fake_pad fake_pad.c
 */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <linux/uhid.h>

static const uint8_t PROCON_DESC[] = {
    0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x06, 0x01, 0xFF, 0x85, 0x21, 0x09, 0x21, 0x75, 0x08, 0x95, 0x30, 0x81, 0x02,
    0x85, 0x30, 0x09, 0x30, 0x75, 0x08, 0x95, 0x30, 0x81, 0x02, 0x85, 0x3F, 0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15,
    0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02, 0x05, 0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x75, 0x04,
    0x95, 0x01, 0x81, 0x42, 0x05, 0x09, 0x75, 0x04, 0x95, 0x01, 0x81, 0x01, 0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09,
    0x33, 0x09, 0x34, 0x16, 0x00, 0x00, 0x27, 0xFF, 0xFF, 0x00, 0x00, 0x75, 0x10, 0x95, 0x04, 0x81, 0x02, 0x06, 0x01,
    0xFF, 0x85, 0x01, 0x09, 0x01, 0x75, 0x08, 0x95, 0x30, 0x91, 0x02, 0x85, 0x10, 0x09, 0x10, 0x75, 0x08, 0x95, 0x30,
    0x91, 0x02, 0xC0,
};

/* The parts of the DualShock 4 Bluetooth descriptor that the kernel drivers use. */
static const uint8_t DS4_DESC[] = {
    0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35, 0x15, 0x00, 0x26,
    0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x75, 0x04, 0x95, 0x01, 0x81,
    0x42, 0x05, 0x09, 0x19, 0x01, 0x29, 0x0E, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x0E, 0x81, 0x02, 0x75, 0x06,
    0x95, 0x01, 0x81, 0x01, 0x05, 0x01, 0x09, 0x33, 0x09, 0x34, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08, 0x95, 0x02,
    0x81, 0x02, 0x06, 0x00, 0xFF, 0x09, 0x20, 0x95, 0x03, 0x81, 0x02, 0x85, 0x05, 0x09, 0x22, 0x95, 0x28, 0xB1, 0x02,
    0x85, 0xA3, 0x09, 0x23, 0x95, 0x30, 0xB1, 0x02, 0x85, 0x11, 0x09, 0x20, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x75, 0x08,
    0x95, 0x4D, 0x81, 0x02, 0x09, 0x21, 0x91, 0x02, 0xC0,
};

/* Sticks on X/Y/Z/Rz, triggers on Brake/Gas, 16 buttons, no output report at all. */
static const uint8_t GENERIC_DESC[] = {
    0x05, 0x01, 0x09, 0x05, 0xA1, 0x01, 0x85, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35, 0x15, 0x00, 0x26,
    0xFF, 0x00, 0x75, 0x08, 0x95, 0x04, 0x81, 0x02, 0x05, 0x02, 0x09, 0xC5, 0x09, 0xC4, 0x95, 0x02, 0x81, 0x02, 0x05,
    0x01, 0x09, 0x39, 0x15, 0x00, 0x25, 0x07, 0x75, 0x04, 0x95, 0x01, 0x81, 0x42, 0x75, 0x04, 0x95, 0x01, 0x81, 0x03,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02, 0xC0,
};

enum kind { PROCON, DS4, GENERIC };
static int fd = -1;
static enum kind kind;
static uint8_t timer_byte;
static volatile sig_atomic_t running = 1;
static int last_a = -1, last_b = -1;

static void on_signal(int s) { (void)s; running = 0; }

static long now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000L + t.tv_nsec / 1000000L;
}

static uint32_t crc32_le(uint32_t crc, const uint8_t *p, size_t n) {
    while (n--) {
        crc ^= *p++;
        for (int i = 0; i < 8; i++) crc = (crc >> 1) ^ ((crc & 1) ? 0xEDB88320u : 0);
    }
    return crc;
}

/* Sony's Bluetooth reports end in a CRC that also covers the HIDP header byte. */
static void sony_crc(uint8_t header, uint8_t *buf, size_t size) {
    uint32_t c = crc32_le(0xFFFFFFFFu, &header, 1);
    c = ~crc32_le(c, buf, size - 4);
    for (int i = 0; i < 4; i++) buf[size - 4 + i] = (uint8_t)(c >> (8 * i));
}

static int send_ev(const struct uhid_event *ev) { return write(fd, ev, sizeof(*ev)) < 0 ? -1 : 0; }

static void send_input(const uint8_t *data, size_t size) {
    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_INPUT2;
    ev.u.input2.size = (uint16_t)size;
    memcpy(ev.u.input2.data, data, size);
    send_ev(&ev);
}

static void rumble(const char *what, int strong, int weak) {
    if (strong == last_a && weak == last_b) return;
    last_a = strong;
    last_b = weak;
    printf("PAD RUMBLE t=%ld strong=%d weak=%d (%s)\n", now_ms(), strong, weak, what);
    fflush(stdout);
}

/* ---- Switch Pro Controller ---- */

static void procon_header(uint8_t *r, uint8_t id) {
    r[0] = id;
    r[1] = timer_byte++;
    r[2] = 0x80; /* battery full, Bluetooth */
    /* centred sticks, 12 bits each */
    r[6] = 0x00; r[7] = 0x08; r[8] = 0x80;
    r[9] = 0x00; r[10] = 0x08; r[11] = 0x80;
}

static void procon_spi(uint32_t addr, uint8_t size, uint8_t *out) {
    memset(out, 0xFF, size); /* erased flash: no user calibration */
    /* Factory stick calibration: centre 0x800, range 0x600 either way. */
    static const uint8_t left[9] = {0x00, 0x06, 0x60, 0x00, 0x08, 0x80, 0x00, 0x06, 0x60};
    static const uint8_t right[9] = {0x00, 0x08, 0x80, 0x00, 0x06, 0x60, 0x00, 0x06, 0x60};
    if (addr == 0x603D && size >= 9) memcpy(out, left, 9);
    if (addr == 0x6046 && size >= 9) memcpy(out, right, 9);
    if (addr == 0x6020 && size >= 24) {
        static const int16_t imu[12] = {0, 0, 0, 16384, 16384, 16384, 0, 0, 0, 13371, 13371, 13371};
        memcpy(out, imu, 24);
    }
}

static void procon_rumble_data(const uint8_t *d) {
    /* Amplitude lives in bits of bytes 1 and 3 of each side; neutral is 00 01 40 40. */
    int left = ((d[1] & 0xFE) >> 1), right = ((d[5] & 0xFE) >> 1);
    rumble("hid-nintendo", left, right);
}

static void procon_output(const uint8_t *d, int size) {
    if (size >= 10 && (d[0] == 0x10 || d[0] == 0x01)) procon_rumble_data(d + 2);
    if (d[0] != 0x01 || size < 11) return; /* 0x80 is the USB handshake: a Bluetooth pad ignores it */
    uint8_t sub = d[10], r[49];
    memset(r, 0, sizeof(r));
    procon_header(r, 0x21);
    r[13] = 0x80;
    r[14] = sub;
    if (sub == 0x02) { /* device info: firmware, type 3 = Pro Controller, MAC */
        static const uint8_t info[] = {0x04, 0x21, 0x03, 0x02, 0x02, 0x00, 0x5E, 0x00, 0x53, 0x01, 0x01, 0x01};
        r[13] = 0x82;
        memcpy(r + 15, info, sizeof(info));
    } else if (sub == 0x10 && size >= 16) {
        uint32_t addr = d[11] | (uint32_t)d[12] << 8 | (uint32_t)d[13] << 16 | (uint32_t)d[14] << 24;
        uint8_t n = d[15] > 0x1D ? 0x1D : d[15];
        r[13] = 0x90;
        memcpy(r + 15, d + 11, 5);
        procon_spi(addr, n, r + 20);
    }
    send_input(r, sizeof(r));
}

static void procon_tick(int press) {
    uint8_t r[49];
    memset(r, 0, sizeof(r));
    procon_header(r, 0x30);
    if (press) r[3] = 0x04; /* B, the bottom face button */
    send_input(r, sizeof(r));
}

/* ---- DualShock 4 ---- */

static int ds4_feature(uint8_t id, uint8_t *out) {
    if (id == 0x05) {
        memset(out, 0, 41);
        out[0] = 0x05;
        int16_t *v = (int16_t *)calloc(17, 2);
        const int16_t cal[17] = {0, 0, 0, 8839, 8839, 8839, -8839, -8839, -8839, 540, 540, 8192, -8192, 8192, -8192, 8192, -8192};
        memcpy(v, cal, sizeof(cal));
        memcpy(out + 1, v, sizeof(cal));
        free(v);
        sony_crc(0xA3, out, 41);
        return 41;
    }
    if (id == 0xA3) {
        memset(out, 0, 49);
        out[0] = 0xA3;
        memcpy(out + 1, "Sep 21 2018", 11);
        out[35] = 0x00; out[36] = 0xA0;
        out[41] = 0x0B; out[42] = 0xA0;
        sony_crc(0xA3, out, 49);
        return 49;
    }
    return 0;
}

static void ds4_output(const uint8_t *d, int size) {
    if (size >= 11 && d[0] == 0x11 && (d[3] & 0x01)) rumble("DualShock 4", d[7], d[6]);
    else if (size >= 6 && d[0] == 0x05 && (d[1] & 0x01)) rumble("DualShock 4 USB", d[5], d[4]);
}

static void ds4_tick(int press) {
    uint8_t r[78];
    memset(r, 0, sizeof(r));
    r[0] = 0x11;
    r[1] = 0xC0;
    r[3] = r[4] = r[5] = r[6] = 0x80;
    r[7] = (uint8_t)(0x08 | (press ? 0x20 : 0)); /* hat released, Cross */
    r[9] = (uint8_t)(timer_byte++ << 2);
    r[32] = 0x1B; /* battery */
    r[35] = 0x00;
    r[37] = r[41] = 0x80; /* no touch */
    sony_crc(0xA1, r, sizeof(r));
    send_input(r, sizeof(r));
}

static void generic_tick(int press) {
    uint8_t r[10] = {0x01, 0x80, 0x80, 0x80, 0x80, 0, 0, 0x08, (uint8_t)(press ? 1 : 0), 0};
    send_input(r, sizeof(r));
}

/* ---- common ---- */

static void create(void) {
    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_CREATE2;
    const uint8_t *desc = kind == PROCON ? PROCON_DESC : kind == DS4 ? DS4_DESC : GENERIC_DESC;
    size_t len = kind == PROCON ? sizeof(PROCON_DESC) : kind == DS4 ? sizeof(DS4_DESC) : sizeof(GENERIC_DESC);
    snprintf((char *)ev.u.create2.name, sizeof(ev.u.create2.name), "%s",
             kind == PROCON ? "Pro Controller" : kind == DS4 ? "Wireless Controller" : "Simulated Pad");
    snprintf((char *)ev.u.create2.uniq, sizeof(ev.u.create2.uniq), "00:00:5e:00:53:%02x", kind + 1);
    ev.u.create2.bus = 0x05; /* Bluetooth */
    ev.u.create2.vendor = kind == PROCON ? 0x057E : kind == DS4 ? 0x054C : 0x3537;
    ev.u.create2.product = kind == PROCON ? 0x2009 : kind == DS4 ? 0x05C4 : 0xFFFF;
    ev.u.create2.version = 0x0100;
    ev.u.create2.rd_size = (uint16_t)len;
    memcpy(ev.u.create2.rd_data, desc, len);
    if (send_ev(&ev) < 0) {
        perror("UHID_CREATE2");
        exit(1);
    }
}

static void handle(const struct uhid_event *ev) {
    if (ev->type == UHID_OUTPUT) {
        if (kind == PROCON) procon_output(ev->u.output.data, ev->u.output.size);
        else if (kind == DS4) ds4_output(ev->u.output.data, ev->u.output.size);
        else printf("PAD OUTPUT id=0x%02x size=%d\n", ev->u.output.data[0], ev->u.output.size);
        fflush(stdout);
    } else if (ev->type == UHID_GET_REPORT) {
        struct uhid_event r;
        memset(&r, 0, sizeof(r));
        r.type = UHID_GET_REPORT_REPLY;
        r.u.get_report_reply.id = ev->u.get_report.id;
        int n = kind == DS4 ? ds4_feature(ev->u.get_report.rnum, r.u.get_report_reply.data) : 0;
        r.u.get_report_reply.size = (uint16_t)n;
        r.u.get_report_reply.err = n ? 0 : EIO;
        send_ev(&r);
    } else if (ev->type == UHID_SET_REPORT) {
        struct uhid_event r;
        memset(&r, 0, sizeof(r));
        r.type = UHID_SET_REPORT_REPLY;
        r.u.set_report_reply.id = ev->u.set_report.id;
        send_ev(&r);
    }
}

int main(int argc, char **argv) {
    const char *mode = argc > 1 ? argv[1] : "";
    if (!strcmp(mode, "procon")) kind = PROCON;
    else if (!strcmp(mode, "ds4")) kind = DS4;
    else if (!strcmp(mode, "generic")) kind = GENERIC;
    else {
        fprintf(stderr, "usage: fake_pad procon|ds4|generic [ms between reports]\n");
        return 2;
    }
    int interval = argc > 2 && atoi(argv[2]) > 0 ? atoi(argv[2]) : 15;
    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    fd = open("/dev/uhid", O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        perror("/dev/uhid");
        return 1;
    }
    create();
    printf("PAD READY %s\n", mode);
    fflush(stdout);
    long next = now_ms(), start = next;
    while (running) {
        struct pollfd p = {fd, POLLIN, 0};
        long wait = next - now_ms();
        if (poll(&p, 1, wait > 0 ? (int)wait : 0) > 0 && (p.revents & POLLIN)) {
            struct uhid_event ev;
            if (read(fd, &ev, sizeof(ev)) > 0) handle(&ev);
        }
        if (now_ms() >= next) {
            next = now_ms() + interval;
            int press = ((now_ms() - start) / 500) % 4 == 1; /* tap the bottom button every 2 s */
            if (kind == PROCON) procon_tick(press);
            else if (kind == DS4) ds4_tick(press);
            else generic_tick(press);
        }
    }
    close(fd);
    return 0;
}
