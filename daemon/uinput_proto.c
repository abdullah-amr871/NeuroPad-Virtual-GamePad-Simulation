/*
 * uinput_proto.c - NeuroPad UHID gamepad daemon
 *
 * A small static binary that the NeuroPad app runs as the Android shell user (through
 * its loopback ADB connection) or as root. The shell user may open /dev/uhid, a normal
 * app may not. The daemon speaks the same line based JSON protocol as AOSP's
 * /system/bin/hid:
 *
 *   stdin  (app -> daemon)
 *     {"command":"register","name":"...","vid":N,"pid":N,"bus":"usb|bluetooth","descriptor":[...]}
 *     {"command":"report","report":[...]}
 *     {"command":"get_report_reply","id":N,"err":N,"report":[...]}
 *     {"command":"set_report_reply","id":N,"err":N}
 *     {"command":"evdev_scan"}                            list physical controllers (Bluetooth, USB HID)
 *     {"command":"evdev_open","path":"/dev/input/eventN"} read one exclusively (EVIOCGRAB)
 *     {"command":"evdev_rumble","strong":N,"weak":N}      0..65535, on the opened controller
 *     {"command":"evdev_hide","vid":N,"pid":N}            grab, and so hide, matching controllers
 *     {"command":"evdev_close"}
 *
 *   stdout (daemon -> app)
 *     {"event":"ready","version":"2.0.0"}                 once, at start
 *     {"event":"registered"}                              virtual device created
 *     {"event":"error","message":"..."}                   fatal problem
 *     {"event":"output","id":1,"reportData":[...]}        rumble / LED output report
 *     {"event":"get_report","id":N,"reportId":N,"reportType":N}
 *     {"event":"set_report","id":N,"reportId":N,"reportType":N,"reportData":[...]}
 *     {"event":"evdev_device","path":"...","name":"...","vid":N,"pid":N,"bus":N,"ff":0|1}
 *     {"event":"evdev_scan_done","count":N}
 *     {"event":"evdev_opened","path":"...","name":"...","vid":N,"pid":N,"bus":N,"ff":0|1,"rw":0|1,
 *      "grabbed":0|1,"abs":[code,min,max,...],"keys":[code,...]}
 *                                                         rw 0: evdev_rumble cannot work, see handle_evdev_open
 *     {"event":"evdev","e":[type,code,value,...]}         one batch per SYN_REPORT
 *     {"event":"evdev_lost"}                              the controller disconnected
 *     {"event":"evdev_hidden","count":N}
 *     {"event":"evdev_error","message":"..."}             not fatal, unlike "error"
 *     {"event":"evdev_rumble_failed","message":"..."}     once, if the controller refuses rumble
 *
 * Diagnostics go to /data/local/tmp/uhid_err.log.
 *
 * Build (static arm64 binary, no NDK needed):
 *   zig cc -target aarch64-linux-musl -static -O2 -s -o uinput_proto uinput_proto.c
 */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <linux/input.h>
#include <linux/uhid.h>
#include <dirent.h>
#include <limits.h>
#include <sys/ioctl.h>

#include "json_mini.h"

#define NEUROPAD_DAEMON_VERSION "2.1.4"
#define LINE_MAX_LEN 16384
#define VID_MICROSOFT 0x045E
#define PID_XBOX_360 0x028E
#define NEUROPAD_PHYS "neuropad-virtual"

static int uhid_fd = -1;
static int dev_created = 0;
static int parsed_vid = 0x054C;
static int parsed_pid = 0x0CE6;
static int parsed_bus = BUS_USB;
static char parsed_name[128] = "NeuroPad Virtual Controller";
static uint8_t parsed_desc[HID_MAX_DESCRIPTOR_SIZE];
static int parsed_desc_len = 0;
static volatile sig_atomic_t running = 1;

static void on_signal(int sig) {
    (void)sig;
    running = 0;
}

/* ------------------------------------------------------------------ helpers */

static int command_is(const char *line, const char *name) {
    char value[32];
    return get_string(line, "command", value, sizeof(value)) && strcmp(value, name) == 0;
}

static void emit_error(const char *what) {
    printf("{\"event\":\"error\",\"message\":\"%s: %s\"}\n", what, strerror(errno));
    fflush(stdout);
    fprintf(stderr, "[uinput_proto] %s: %s (errno=%d)\n", what, strerror(errno), errno);
}

static int write_event(const struct uhid_event *ev, const char *what) {
    ssize_t ret = write(uhid_fd, ev, sizeof(*ev));
    if (ret < 0) {
        fprintf(stderr, "[uinput_proto] %s failed: %s (errno=%d)\n", what, strerror(errno), errno);
        return -1;
    }
    return 0;
}

/* ------------------------------------------------------------------ device setup */

/*
 * Descriptor fix-ups for the Microsoft profiles, so that Android's key layouts map the
 * sticks and triggers the way games expect. These are unchanged from NeuroPad 1.0.
 */
static void patch_microsoft_descriptor(void) {
    /* 1. Xbox 360: triggers Z/Rz -> Simulation Controls Brake/Accelerator (ABS_BRAKE/ABS_GAS). */
    for (int i = 0; i < parsed_desc_len - 3; i++) {
        if (parsed_desc[i] == 0x09 && parsed_desc[i + 1] == 0x32 &&
            parsed_desc[i + 2] == 0x09 && parsed_desc[i + 3] == 0x35) {
            if (parsed_desc_len + 4 > (int)sizeof(parsed_desc)) break;
            memmove(&parsed_desc[i + 8], &parsed_desc[i + 4], (size_t)(parsed_desc_len - (i + 4)));
            parsed_desc[i] = 0x05;     /* Usage Page */
            parsed_desc[i + 1] = 0x02; /*   Simulation Controls */
            parsed_desc[i + 2] = 0x09; /* Usage */
            parsed_desc[i + 3] = 0xC5; /*   Brake */
            parsed_desc[i + 4] = 0x09; /* Usage */
            parsed_desc[i + 5] = 0xC4; /*   Accelerator */
            parsed_desc[i + 6] = 0x05; /* Usage Page */
            parsed_desc[i + 7] = 0x01; /*   Generic Desktop */
            parsed_desc_len += 4;
            fprintf(stderr, "[uinput_proto] Xbox 360 triggers mapped to Brake/Accelerator\n");
            break;
        }
    }
    /* 2. Right stick Rx/Ry -> Z/Rz. */
    for (int i = 0; i < parsed_desc_len - 7; i++) {
        if (parsed_desc[i] == 0x09 && parsed_desc[i + 1] == 0x30 &&
            parsed_desc[i + 2] == 0x09 && parsed_desc[i + 3] == 0x31 &&
            parsed_desc[i + 4] == 0x09 && parsed_desc[i + 5] == 0x33 &&
            parsed_desc[i + 6] == 0x09 && parsed_desc[i + 7] == 0x34) {
            parsed_desc[i + 5] = 0x32;
            parsed_desc[i + 7] = 0x35;
            fprintf(stderr, "[uinput_proto] Xbox right stick mapped to Z/Rz\n");
        }
    }
    /* 3. Bluetooth profile: Throttle -> Brake, otherwise Android takes screenshots on LT. */
    for (int i = 0; i < parsed_desc_len - 3; i++) {
        if (parsed_desc[i] == 0x09 && parsed_desc[i + 1] == 0xC3 &&
            parsed_desc[i + 2] == 0x09 && parsed_desc[i + 3] == 0xC4) {
            parsed_desc[i + 1] = 0xC5;
            fprintf(stderr, "[uinput_proto] Xbox Bluetooth triggers mapped to Brake/Accelerator\n");
        }
    }
}

static void handle_uhid_event(const struct uhid_event *ev);

/*
 * The kernel sends UHID_START once a driver has bound to the new device. Reporting
 * "registered" before that (as 2.1.1 did) let the app send input that the kernel dropped.
 * Other events that arrive meanwhile are handled normally. Gives up after one second:
 * some kernels start the device without telling.
 */
static void wait_for_start(void) {
    for (int waited = 0; waited < 1000;) {
        struct pollfd pfd = {uhid_fd, POLLIN, 0};
        int r = poll(&pfd, 1, 50);
        waited += 50;
        if (r <= 0 || !(pfd.revents & POLLIN)) continue;
        struct uhid_event ev;
        while (read(uhid_fd, &ev, sizeof(ev)) > 0) {
            if (ev.type == UHID_START) {
                fprintf(stderr, "[uinput_proto] UHID_START after ~%d ms\n", waited);
                return;
            }
            handle_uhid_event(&ev);
        }
    }
    fprintf(stderr, "[uinput_proto] no UHID_START within 1 s, continuing\n");
}

static void destroy_device(void) {
    if (uhid_fd < 0) return;
    if (dev_created) {
        struct uhid_event ev;
        memset(&ev, 0, sizeof(ev));
        ev.type = UHID_DESTROY;
        write_event(&ev, "UHID_DESTROY");
        dev_created = 0;
    }
    close(uhid_fd);
    uhid_fd = -1;
}

static int create_device(void) {
    destroy_device(); /* a second "register" replaces the previous device */

    if (parsed_desc_len <= 0) {
        errno = EINVAL;
        emit_error("register without a descriptor");
        return -1;
    }
    uhid_fd = open("/dev/uhid", O_RDWR | O_CLOEXEC | O_NONBLOCK);
    if (uhid_fd < 0) {
        emit_error("cannot open /dev/uhid");
        return -1;
    }
    /* The Xbox 360 profile is left alone: Android's layout for 045E:028E already maps
     * Rx/Ry to the right stick and Z/Rz to the triggers. Moving the right stick to Z/Rz
     * (as 1.0 did for every Microsoft profile) made it drive the triggers instead. */
    if (parsed_vid == VID_MICROSOFT && parsed_pid != PID_XBOX_360) patch_microsoft_descriptor();

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_CREATE2;
    strncpy((char *)ev.u.create2.name, parsed_name, sizeof(ev.u.create2.name) - 1);
    /* Marks the device as ours, so that evdev_scan never offers it as a physical controller.
     * phys is not used by Android or the kernel drivers to identify a controller. */
    strncpy((char *)ev.u.create2.phys, NEUROPAD_PHYS, sizeof(ev.u.create2.phys) - 1);
    /*
     * create2.uniq is left empty on purpose. With a valid MAC address the kernel's Sony
     * drivers would bind to the DualShock 4 profile and expect Sony's own report layout,
     * which this virtual device does not use.
     */
    ev.u.create2.rd_size = (uint16_t)parsed_desc_len;
    ev.u.create2.bus = (uint16_t)parsed_bus;
    ev.u.create2.vendor = (uint32_t)parsed_vid;
    ev.u.create2.product = (uint32_t)parsed_pid;
    memcpy(ev.u.create2.rd_data, parsed_desc, (size_t)parsed_desc_len);

    if (write(uhid_fd, &ev, sizeof(ev)) < 0) {
        emit_error("UHID_CREATE2 failed");
        close(uhid_fd);
        uhid_fd = -1;
        return -1;
    }
    dev_created = 1;
    wait_for_start();
    fprintf(stderr, "[uinput_proto] registered %s (VID=0x%04X PID=0x%04X BUS=0x%04X DESC_LEN=%d)\n",
            parsed_name, parsed_vid, parsed_pid, parsed_bus, parsed_desc_len);
    printf("{\"event\":\"registered\"}\n");
    fflush(stdout);
    return 0;
}


/* ------------------------------------------------------------------ physical controllers (evdev) */

/*
 * Controllers that Android already drives itself (Bluetooth, USB HID) cannot be claimed
 * over USB by the app. The shell user may read /dev/input, so the daemon reads them here,
 * takes them away from Android with EVIOCGRAB (otherwise every press would arrive twice,
 * once from the real controller and once from the virtual one) and forwards the events.
 */
#define BITS_LONG (sizeof(long) * 8)
#define NLONGS(x) (((x) + BITS_LONG - 1) / BITS_LONG)
#define TEST_BIT(bit, array) (((array)[(bit) / BITS_LONG] >> ((bit) % BITS_LONG)) & 1UL)
#define MAX_HIDDEN 8

/* Problems with a physical controller are reported without ending the session. */
static void emit_evdev_error(const char *what) {
    printf("{\"event\":\"evdev_error\",\"message\":\"%s: %s\"}\n", what, strerror(errno));
    fflush(stdout);
    fprintf(stderr, "[uinput_proto] %s: %s (errno=%d)\n", what, strerror(errno), errno);
}

static int evdev_fd = -1;
static int evdev_ff_id = -1;
static int evdev_writable = 0;
static int hidden_fds[MAX_HIDDEN];
static int hidden_count = 0;

static void print_json_string(const char *s) {
    putchar('"');
    for (; *s; s++) {
        unsigned char c = (unsigned char)*s;
        if (c == '"' || c == '\\') printf("\\%c", c);
        else if (c < 0x20) printf("\\u%04x", c);
        else putchar(c);
    }
    putchar('"');
}

/*
 * Skips software devices that are not controllers someone is holding: uinput devices
 * (/sys/devices/virtual/input/...). Devices created through uhid are kept, because
 * Android's Bluetooth stack creates every Bluetooth controller that way
 * (/sys/devices/virtual/misc/uhid/...); NeuroPad's own controller among them is
 * recognised by its phys string instead (see is_own_device).
 */
static int is_software_input(const char *event_name) {
    char link[PATH_MAX], real[PATH_MAX];
    snprintf(link, sizeof(link), "/sys/class/input/%s/device", event_name);
    if (!realpath(link, real)) return 0;
    return strstr(real, "/devices/virtual/") != NULL && strstr(real, "/misc/uhid/") == NULL;
}

static int is_uhid_input(const char *event_name) {
    char link[PATH_MAX], real[PATH_MAX];
    snprintf(link, sizeof(link), "/sys/class/input/%s/device", event_name);
    if (!realpath(link, real)) return 0;
    return strstr(real, "/misc/uhid/") != NULL;
}

static int is_own_device(int fd) {
    char phys[64] = "";
    if (ioctl(fd, EVIOCGPHYS(sizeof(phys) - 1), phys) < 0) return 0;
    return strcmp(phys, NEUROPAD_PHYS) == 0;
}

/* A gamepad has gamepad or joystick buttons and at least one stick axis. */
static int is_controller(int fd, int *has_ff) {
    unsigned long ev_bits[NLONGS(EV_MAX + 1)];
    unsigned long key_bits[NLONGS(KEY_MAX + 1)];
    memset(ev_bits, 0, sizeof(ev_bits));
    memset(key_bits, 0, sizeof(key_bits));
    if (ioctl(fd, EVIOCGBIT(0, sizeof(ev_bits)), ev_bits) < 0) return 0;
    if (!TEST_BIT(EV_KEY, ev_bits) || !TEST_BIT(EV_ABS, ev_bits)) return 0;
    if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(key_bits)), key_bits) < 0) return 0;
    int buttons = TEST_BIT(BTN_GAMEPAD, key_bits) || TEST_BIT(BTN_EAST, key_bits) ||
                  TEST_BIT(BTN_JOYSTICK, key_bits) || TEST_BIT(BTN_START, key_bits);
    if (has_ff) *has_ff = TEST_BIT(EV_FF, ev_bits) ? 1 : 0;
    return buttons;
}

static void print_identity(int fd, const char *path, int ff) {
    char name[128] = "";
    struct input_id id;
    memset(&id, 0, sizeof(id));
    ioctl(fd, EVIOCGNAME(sizeof(name) - 1), name);
    ioctl(fd, EVIOCGID, &id);
    printf("\"path\":");
    print_json_string(path);
    printf(",\"name\":");
    print_json_string(name);
    printf(",\"vid\":%d,\"pid\":%d,\"bus\":%d,\"ff\":%d", id.vendor, id.product, id.bustype, ff);
}

/* Calls fn for every physical controller node; stops early when fn returns non-zero. */
static int for_each_controller(int (*fn)(int fd, const char *path, int ff, void *arg), void *arg) {
    DIR *dir = opendir("/dev/input");
    if (!dir) {
        emit_evdev_error("cannot list /dev/input");
        return 0;
    }
    int count = 0;
    struct dirent *e;
    while ((e = readdir(dir)) != NULL) {
        if (strncmp(e->d_name, "event", 5) != 0 || is_software_input(e->d_name)) continue;
        char path[300];
        snprintf(path, sizeof(path), "/dev/input/%s", e->d_name);
        int fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK);
        if (fd < 0) continue;
        int ff = 0;
        if (!is_own_device(fd) && is_controller(fd, &ff)) {
            count++;
            int stop = fn(fd, path, ff, arg);
            if (stop) {
                closedir(dir);
                return count;
            }
        }
        close(fd);
    }
    closedir(dir);
    return count;
}

static int scan_one(int fd, const char *path, int ff, void *arg) {
    (void)arg;
    printf("{\"event\":\"evdev_device\",");
    print_identity(fd, path, ff);
    printf("}\n");
    return 0;
}

static void handle_evdev_scan(void) {
    int count = for_each_controller(scan_one, NULL);
    printf("{\"event\":\"evdev_scan_done\",\"count\":%d}\n", count);
    fflush(stdout);
}

static void evdev_close(void) {
    if (evdev_fd < 0) return;
    if (evdev_ff_id >= 0) {
        ioctl(evdev_fd, EVIOCRMFF, evdev_ff_id);
        evdev_ff_id = -1;
    }
    ioctl(evdev_fd, EVIOCGRAB, 0);
    close(evdev_fd);
    evdev_fd = -1;
}

/* Prints the current value of every key and axis, as if it had just changed. */
static void print_state_batch(void) {
    unsigned long key_bits[NLONGS(KEY_MAX + 1)], key_state[NLONGS(KEY_MAX + 1)];
    unsigned long abs_bits[NLONGS(ABS_MAX + 1)];
    memset(key_bits, 0, sizeof(key_bits));
    memset(key_state, 0, sizeof(key_state));
    memset(abs_bits, 0, sizeof(abs_bits));
    ioctl(evdev_fd, EVIOCGBIT(EV_KEY, sizeof(key_bits)), key_bits);
    ioctl(evdev_fd, EVIOCGKEY(sizeof(key_state)), key_state);
    ioctl(evdev_fd, EVIOCGBIT(EV_ABS, sizeof(abs_bits)), abs_bits);
    printf("{\"event\":\"evdev\",\"e\":[");
    int first = 1;
    for (int k = 0; k <= KEY_MAX; k++) {
        if (!TEST_BIT(k, key_bits)) continue;
        printf(first ? "%d,%d,%d" : ",%d,%d,%d", EV_KEY, k, (int)TEST_BIT(k, key_state));
        first = 0;
    }
    for (int a = 0; a <= ABS_MAX; a++) {
        struct input_absinfo info;
        if (!TEST_BIT(a, abs_bits) || ioctl(evdev_fd, EVIOCGABS(a), &info) < 0) continue;
        printf(first ? "%d,%d,%d" : ",%d,%d,%d", EV_ABS, a, info.value);
        first = 0;
    }
    printf("]}\n");
}

static void handle_evdev_open(const char *line) {
    char path[64];
    if (!get_string(line, "path", path, sizeof(path)) || strncmp(path, "/dev/input/event", 16) != 0) {
        errno = EINVAL;
        emit_evdev_error("evdev_open needs a /dev/input/event path");
        return;
    }
    evdev_close();
    /*
     * Playing a force-feedback effect is a write() to the event node. Since Android 10 the
     * SELinux policy lets the shell user only read /dev/input, so without root the node opens
     * read-only and evdev_rumble cannot work, even though the pad reports EV_FF and EVIOCSFF
     * succeeds. "rw":0 tells the app to rumble the pad through Android's own InputDevice
     * vibrator instead, which keeps working while this program holds the grab.
     */
    evdev_writable = 1;
    int fd = open(path, O_RDWR | O_CLOEXEC | O_NONBLOCK);
    if (fd < 0) {
        evdev_writable = 0;
        fd = open(path, O_RDONLY | O_CLOEXEC | O_NONBLOCK);
    }
    if (fd < 0) {
        emit_evdev_error("cannot open the controller");
        return;
    }
    int ff = 0;
    if (is_own_device(fd) || !is_controller(fd, &ff)) {
        close(fd);
        errno = ENODEV;
        emit_evdev_error("not a controller");
        return;
    }
    evdev_fd = fd;
    int grabbed = ioctl(fd, EVIOCGRAB, 1) == 0;
    if (!grabbed) fprintf(stderr, "[uinput_proto] EVIOCGRAB failed: %s\n", strerror(errno));

    unsigned long key_bits[NLONGS(KEY_MAX + 1)], abs_bits[NLONGS(ABS_MAX + 1)];
    memset(key_bits, 0, sizeof(key_bits));
    memset(abs_bits, 0, sizeof(abs_bits));
    ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(key_bits)), key_bits);
    ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(abs_bits)), abs_bits);

    printf("{\"event\":\"evdev_opened\",");
    print_identity(fd, path, ff);
    printf(",\"rw\":%d,\"grabbed\":%d,\"abs\":[", evdev_writable, grabbed);
    int first = 1;
    for (int a = 0; a <= ABS_MAX; a++) {
        struct input_absinfo info;
        if (!TEST_BIT(a, abs_bits) || ioctl(fd, EVIOCGABS(a), &info) < 0) continue;
        printf(first ? "%d,%d,%d" : ",%d,%d,%d", a, info.minimum, info.maximum);
        first = 0;
    }
    printf("],\"keys\":[");
    first = 1;
    for (int k = 0; k <= KEY_MAX; k++) {
        if (!TEST_BIT(k, key_bits)) continue;
        printf(first ? "%d" : ",%d", k);
        first = 0;
    }
    printf("]}\n");
    print_state_batch();
    fflush(stdout);
    fprintf(stderr, "[uinput_proto] reading %s (grabbed=%d ff=%d rw=%d)\n", path, grabbed, ff, evdev_writable);
}

/* Reported once per controller: a failure repeats for every rumble command. */
static void emit_rumble_failed(void) {
    static int reported_fd = -1;
    if (reported_fd == evdev_fd) return;
    reported_fd = evdev_fd;
    printf("{\"event\":\"evdev_rumble_failed\",\"message\":\"%s\"}\n", strerror(errno));
    fflush(stdout);
}

static void handle_evdev_rumble(const char *line) {
    if (evdev_fd < 0) return;
    int strong = get_int(line, "strong", 0);
    int weak = get_int(line, "weak", 0);
    if (strong < 0) strong = 0;
    if (strong > 0xFFFF) strong = 0xFFFF;
    if (weak < 0) weak = 0;
    if (weak > 0xFFFF) weak = 0xFFFF;

    struct input_event play;
    memset(&play, 0, sizeof(play));
    play.type = EV_FF;
    if (strong == 0 && weak == 0) {
        if (evdev_ff_id < 0) return;
        play.code = (uint16_t)evdev_ff_id;
        play.value = 0;
        if (write(evdev_fd, &play, sizeof(play)) < 0) fprintf(stderr, "[uinput_proto] rumble stop: %s\n", strerror(errno));
        return;
    }
    struct ff_effect effect;
    memset(&effect, 0, sizeof(effect));
    effect.type = FF_RUMBLE;
    effect.id = (int16_t)evdev_ff_id; /* -1 uploads a new effect, otherwise updates it */
    effect.u.rumble.strong_magnitude = (uint16_t)strong;
    effect.u.rumble.weak_magnitude = (uint16_t)weak;
    /* 0 = play until stopped. A fixed length (2.1.0 used 5 s) cut long rumbles off, because
     * the app only sends a new command when the strength changes. The app's own watchdog,
     * and evdev_close on exit, still stop the motors. */
    effect.replay.length = 0;
    if (ioctl(evdev_fd, EVIOCSFF, &effect) < 0) {
        emit_rumble_failed();
        return;
    }
    evdev_ff_id = effect.id;
    play.code = (uint16_t)evdev_ff_id;
    play.value = 1;
    if (write(evdev_fd, &play, sizeof(play)) < 0) emit_rumble_failed();
}

struct hide_target {
    int vid, pid;
};

static int hide_one(int fd, const char *path, int ff, void *arg) {
    (void)ff;
    struct hide_target *t = (struct hide_target *)arg;
    struct input_id id;
    if (hidden_count >= MAX_HIDDEN || ioctl(fd, EVIOCGID, &id) < 0) return 0;
    if (id.vendor != t->vid || id.product != t->pid) return 0;
    /* Only the USB pad the app reads is hidden. A Bluetooth pad of the same model is a
     * different controller (uhid, under /misc/uhid/) and must stay usable. */
    const char *slash = strrchr(path, '/');
    if (slash && is_uhid_input(slash + 1)) return 0;
    int keep = dup(fd);
    if (keep < 0) return 0;
    if (ioctl(keep, EVIOCGRAB, 1) == 0) {
        hidden_fds[hidden_count++] = keep;
        fprintf(stderr, "[uinput_proto] hid %s from Android\n", path);
    } else {
        close(keep);
    }
    return 0;
}

static void handle_evdev_hide(const char *line) {
    struct hide_target t = {get_int(line, "vid", -1), get_int(line, "pid", -1)};
    int before = hidden_count;
    if (t.vid >= 0 && t.pid >= 0) for_each_controller(hide_one, &t);
    printf("{\"event\":\"evdev_hidden\",\"count\":%d}\n", hidden_count - before);
    fflush(stdout);
}

static void release_hidden(void) {
    for (int i = 0; i < hidden_count; i++) {
        ioctl(hidden_fds[i], EVIOCGRAB, 0);
        close(hidden_fds[i]);
    }
    hidden_count = 0;
}

/* Reads every pending event; returns -1 when the controller has gone away. */
static int read_evdev(void) {
    static int batch[3 * 256];
    static int batch_len = 0;
    struct input_event evs[64];
    for (;;) {
        ssize_t r = read(evdev_fd, evs, sizeof(evs));
        if (r < 0) {
            if (errno == EAGAIN || errno == EINTR) return 0;
            return -1;
        }
        if (r == 0) return -1;
        int n = (int)(r / (ssize_t)sizeof(evs[0]));
        for (int i = 0; i < n; i++) {
            const struct input_event *ev = &evs[i];
            if (ev->type == EV_SYN && ev->code == SYN_DROPPED) {
                batch_len = 0;
                print_state_batch();
                continue;
            }
            if (ev->type == EV_SYN && ev->code == SYN_REPORT) {
                if (batch_len > 0) {
                    printf("{\"event\":\"evdev\",\"e\":[");
                    for (int j = 0; j < batch_len; j++) printf(j ? ",%d" : "%d", batch[j]);
                    printf("]}\n");
                    batch_len = 0;
                }
                continue;
            }
            if ((ev->type != EV_KEY && ev->type != EV_ABS) || (ev->type == EV_KEY && ev->value == 2)) continue; /* skip autorepeat */
            if (batch_len + 3 > (int)(sizeof(batch) / sizeof(batch[0]))) continue;
            batch[batch_len++] = ev->type;
            batch[batch_len++] = ev->code;
            batch[batch_len++] = ev->value;
        }
        if (fflush(stdout) != 0) {
            running = 0;
            return 0;
        }
    }
}

/* ------------------------------------------------------------------ stdin commands */

static void handle_register(const char *line) {
    char bus[16];
    parsed_vid = get_int(line, "vid", parsed_vid);
    parsed_pid = get_int(line, "pid", parsed_pid);
    /* Only the value of "bus" is inspected. 1.0 searched the whole rest of the line. */
    if (get_string(line, "bus", bus, sizeof(bus))) {
        parsed_bus = strcmp(bus, "bluetooth") == 0 ? BUS_BLUETOOTH : BUS_USB;
    }
    get_string(line, "name", parsed_name, sizeof(parsed_name));
    parsed_desc_len = get_int_array(line, "descriptor", parsed_desc, (int)sizeof(parsed_desc) - 8);
    create_device();
}

static void handle_report(const char *line) {
    static uint8_t report[UHID_DATA_MAX];
    memset(report, 0, sizeof(report));
    int len = get_int_array(line, "report", report, (int)sizeof(report));
    if (len <= 0) len = get_int_array(line, "data", report, (int)sizeof(report));
    if (len <= 0) return;

    if (parsed_vid == VID_MICROSOFT && len >= 10) {
        /* The analog triggers already report LT/RT; the digital copies (bits 0-1 of byte 9)
         * would be seen as extra buttons. Bits 6-7 of byte 8 are LB/RB and must stay. */
        report[9] &= (uint8_t)~0x03;
    }
    int size = len;
    if (parsed_vid == VID_MICROSOFT && (parsed_pid == 0x02FD || parsed_pid == 0x0B13) && size < 16) {
        size = 16; /* the Bluetooth Xbox drivers expect at least 16 bytes */
    }

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_INPUT; /* same event type as 1.0; every Android kernel accepts it */
    ev.u.input.size = (uint16_t)size;
    memcpy(ev.u.input.data, report, (size_t)size);
    write_event(&ev, "UHID_INPUT");
}

static void handle_get_report_reply(const char *line) {
    static uint8_t report[UHID_DATA_MAX];
    memset(report, 0, sizeof(report));
    int len = get_int_array(line, "report", report, (int)sizeof(report));
    /* The app historically called the field "error"; the daemon looked for "err". */
    int err = get_int(line, "err", get_int(line, "error", 0));

    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_GET_REPORT_REPLY;
    ev.u.get_report_reply.id = (uint32_t)get_int(line, "id", 0);
    ev.u.get_report_reply.err = (uint16_t)err;
    ev.u.get_report_reply.size = (uint16_t)len;
    memcpy(ev.u.get_report_reply.data, report, (size_t)len);
    write_event(&ev, "UHID_GET_REPORT_REPLY");
}

static void handle_set_report_reply(const char *line) {
    struct uhid_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = UHID_SET_REPORT_REPLY;
    ev.u.set_report_reply.id = (uint32_t)get_int(line, "id", 0);
    ev.u.set_report_reply.err = (uint16_t)get_int(line, "err", get_int(line, "error", 0));
    write_event(&ev, "UHID_SET_REPORT_REPLY");
}

static void handle_line(const char *line) {
    if (command_is(line, "register")) {
        handle_register(line);
        return;
    }
    if (command_is(line, "evdev_scan")) {
        handle_evdev_scan();
        return;
    }
    if (command_is(line, "evdev_open")) {
        handle_evdev_open(line);
        return;
    }
    if (command_is(line, "evdev_rumble")) {
        handle_evdev_rumble(line);
        return;
    }
    if (command_is(line, "evdev_hide")) {
        handle_evdev_hide(line);
        return;
    }
    if (command_is(line, "evdev_close")) {
        evdev_close();
        return;
    }
    if (!dev_created || uhid_fd < 0) return;
    if (command_is(line, "report")) handle_report(line);
    else if (command_is(line, "get_report_reply")) handle_get_report_reply(line);
    else if (command_is(line, "set_report_reply")) handle_set_report_reply(line);
}

/* ------------------------------------------------------------------ kernel events */

static void print_bytes(const uint8_t *data, int size, int min_size) {
    int n = size < min_size ? min_size : size;
    for (int i = 0; i < n; i++) {
        printf(i ? ",%d" : "%d", i < size ? data[i] : 0);
    }
}

static void handle_uhid_event(const struct uhid_event *ev) {
    switch (ev->type) {
    case UHID_OUTPUT: {
        int size = ev->u.output.size;
        if (size <= 0 || size > UHID_DATA_MAX) break;
        printf("{\"event\":\"output\",\"id\":1,\"reportData\":[");
        print_bytes(ev->u.output.data, size, 16); /* padded so the app can index freely */
        printf("]}\n");
        break;
    }
    case UHID_GET_REPORT:
        printf("{\"event\":\"get_report\",\"id\":%u,\"reportId\":%u,\"reportType\":%u}\n",
               ev->u.get_report.id, ev->u.get_report.rnum, ev->u.get_report.rtype);
        break;
    case UHID_SET_REPORT: {
        int size = ev->u.set_report.size;
        if (size < 0) size = 0;
        if (size > UHID_DATA_MAX) size = UHID_DATA_MAX;
        printf("{\"event\":\"set_report\",\"id\":%u,\"reportId\":%u,\"reportType\":%u,\"reportData\":[",
               ev->u.set_report.id, ev->u.set_report.rnum, ev->u.set_report.rtype);
        print_bytes(ev->u.set_report.data, size, 0);
        printf("]}\n");
        break;
    }
    default:
        return; /* START / STOP / OPEN / CLOSE need no answer */
    }
    if (fflush(stdout) != 0) running = 0; /* the app is gone */
}

/* ------------------------------------------------------------------ main loop */

int main(int argc, char **argv) {
    if (argc > 1 && strcmp(argv[1], "--version") == 0) {
        printf("%s\n", NEUROPAD_DAEMON_VERSION);
        return 0;
    }

    int err_fd = open("/data/local/tmp/uhid_err.log", O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (err_fd >= 0) {
        dup2(err_fd, 2);
        close(err_fd);
    }
    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    signal(SIGHUP, on_signal);
    signal(SIGPIPE, SIG_IGN); /* a closed stdout is detected through fflush() instead */
    setvbuf(stdout, NULL, _IOFBF, 8192);

    fprintf(stderr, "[uinput_proto] %s started, waiting for registration\n", NEUROPAD_DAEMON_VERSION);
    printf("{\"event\":\"ready\",\"version\":\"%s\"}\n", NEUROPAD_DAEMON_VERSION);
    fflush(stdout);

    static char line[LINE_MAX_LEN];
    int line_len = 0;
    int skipping = 0; /* inside an over-long line that is being discarded */

    while (running) {
        /* A negative fd is ignored by poll(), so absent devices simply never fire. */
        struct pollfd pfds[3];
        pfds[0].fd = STDIN_FILENO;
        pfds[0].events = POLLIN;
        pfds[0].revents = 0;
        pfds[1].fd = uhid_fd;
        pfds[1].events = POLLIN;
        pfds[1].revents = 0;
        pfds[2].fd = evdev_fd;
        pfds[2].events = POLLIN;
        pfds[2].revents = 0;

        if (poll(pfds, 3, -1) < 0) {
            if (errno == EINTR) continue;
            break;
        }

        /* POLLHUP / POLLERR without POLLIN must end the loop too; 1.0 only looked at
         * POLLIN and could spin at 100 % CPU after the app side went away. */
        if (pfds[0].revents & (POLLIN | POLLHUP | POLLERR | POLLNVAL)) {
            char chunk[4096];
            ssize_t r = read(STDIN_FILENO, chunk, sizeof(chunk));
            if (r < 0 && (errno == EINTR || errno == EAGAIN)) continue;
            if (r <= 0) {
                fprintf(stderr, "[uinput_proto] stdin closed, exiting\n");
                break;
            }
            for (ssize_t i = 0; i < r; i++) {
                char c = chunk[i];
                if (c == '\n' || c == '\r') {
                    if (!skipping && line_len > 0) {
                        line[line_len] = '\0';
                        handle_line(line);
                    }
                    line_len = 0;
                    skipping = 0;
                } else if (!skipping) {
                    if (line_len < LINE_MAX_LEN - 1) {
                        line[line_len++] = c;
                    } else {
                        skipping = 1; /* never act on a truncated command */
                        line_len = 0;
                    }
                }
            }
        }

        if (evdev_fd >= 0 && pfds[2].revents) {
            int gone = (pfds[2].revents & (POLLHUP | POLLERR | POLLNVAL)) != 0;
            if (!gone && (pfds[2].revents & POLLIN)) gone = read_evdev() < 0;
            if (gone) {
                fprintf(stderr, "[uinput_proto] the physical controller went away\n");
                close(evdev_fd);
                evdev_fd = -1;
                evdev_ff_id = -1;
                printf("{\"event\":\"evdev_lost\"}\n");
                fflush(stdout);
            }
        }

        if (uhid_fd >= 0 && (pfds[1].revents & POLLIN)) {
            struct uhid_event ev;
            while (read(uhid_fd, &ev, sizeof(ev)) > 0) handle_uhid_event(&ev);
        } else if (uhid_fd >= 0 && (pfds[1].revents & (POLLHUP | POLLERR | POLLNVAL))) {
            fprintf(stderr, "[uinput_proto] /dev/uhid went away, exiting\n");
            break;
        }
    }

    evdev_close();
    release_hidden();
    destroy_device();
    fprintf(stderr, "[uinput_proto] stopped\n");
    return 0;
}
