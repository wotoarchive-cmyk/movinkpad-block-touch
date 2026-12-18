#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <netinet/in.h>
#include <poll.h>
#include <signal.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define LISTEN_PORT 27411
#define PID_FILE "/data/local/tmp/touchlockd.pid"
#define MAX_KEY_DEVS 8
#define MAX_POLL_FDS (2 + MAX_KEY_DEVS)
#define POWER_PANIC_COUNT 3
#define POWER_PANIC_WINDOW_MS 1500

#define BITS_PER_LONG (sizeof(unsigned long) * 8)
#define NBITS(x) ((((x) - 1) / BITS_PER_LONG) + 1)
#define TEST_BIT(bit, arr) (((arr)[(bit) / BITS_PER_LONG] >> ((bit) % BITS_PER_LONG)) & 1UL)

static volatile sig_atomic_t g_running = 1;
static int g_touch_fd = -1;
static bool g_locked = false;
static char g_touch_path[64] = {0};
static char g_touch_name[128] = {0};

static int g_key_fds[MAX_KEY_DEVS];
static int g_key_count = 0;
static bool g_vol_up_pressed = false;
static bool g_vol_down_pressed = false;
static uint64_t g_power_times_ms[POWER_PANIC_COUNT] = {0};
static int g_power_idx = 0;

static void handle_signal(int sig) {
    (void)sig;
    g_running = 0;
}

static uint64_t now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000ULL);
}

static bool str_contains_ci(const char *haystack, const char *needle) {
    if (!haystack || !needle) return false;
    size_t nlen = strlen(needle);
    if (nlen == 0) return true;
    for (const char *p = haystack; *p; p++) {
        size_t i = 0;
        while (i < nlen && p[i]) {
            char a = p[i];
            char b = needle[i];
            if (a >= 'A' && a <= 'Z') a = (char)(a + 32);
            if (b >= 'A' && b <= 'Z') b = (char)(b + 32);
            if (a != b) break;
            i++;
        }
        if (i == nlen) return true;
    }
    return false;
}

static bool find_touchscreen_device(char *out_path, size_t path_sz, char *out_name, size_t name_sz) {
    char fallback_path[64] = {0};
    char fallback_name[128] = {0};

    for (int i = 0; i < 32; i++) {
        char path[64];
        snprintf(path, sizeof(path), "/dev/input/event%d", i);
        int fd = open(path, O_RDONLY | O_NONBLOCK);
        if (fd < 0) continue;

        char name[128] = {0};
        if (ioctl(fd, EVIOCGNAME(sizeof(name) - 1), name) < 0) {
            close(fd);
            continue;
        }

        // Never touch Wacom / stylus / pen controllers
        if (str_contains_ci(name, "stylus") ||
            str_contains_ci(name, "wacom") ||
            str_contains_ci(name, "0531:") ||
            str_contains_ci(name, "pen")) {
            close(fd);
            continue;
        }

        // Exact match for MovinkPad 11 capacitive touch controller
        if (strcmp(name, "NVTCapacitiveTouchScreen") == 0) {
            snprintf(out_path, path_sz, "%s", path);
            snprintf(out_name, name_sz, "%s", name);
            close(fd);
            return true;
        }

        // Fallback: multi-touch device without BTN_TOOL_PEN
        unsigned long ev_bits[NBITS(EV_MAX)] = {0};
        unsigned long abs_bits[NBITS(ABS_MAX)] = {0};
        unsigned long key_bits[NBITS(KEY_MAX)] = {0};
        ioctl(fd, EVIOCGBIT(0, sizeof(ev_bits)), ev_bits);
        if (TEST_BIT(EV_ABS, ev_bits)) {
            ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(abs_bits)), abs_bits);
            ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(key_bits)), key_bits);
            if (TEST_BIT(ABS_MT_POSITION_X, abs_bits) &&
                TEST_BIT(ABS_MT_POSITION_Y, abs_bits) &&
                !TEST_BIT(BTN_TOOL_PEN, key_bits)) {
                if (fallback_path[0] == '\0') {
                    snprintf(fallback_path, sizeof(fallback_path), "%s", path);
                    snprintf(fallback_name, sizeof(fallback_name), "%s", name);
                }
            }
        }
        close(fd);
    }

    if (fallback_path[0] != '\0') {
        snprintf(out_path, path_sz, "%s", fallback_path);
        snprintf(out_name, name_sz, "%s", fallback_name);
        return true;
    }
    return false;
}

static void open_hardware_key_devices(void) {
    g_key_count = 0;
    for (int i = 0; i < 32 && g_key_count < MAX_KEY_DEVS; i++) {
        char path[64];
        snprintf(path, sizeof(path), "/dev/input/event%d", i);
        int fd = open(path, O_RDONLY | O_NONBLOCK);
        if (fd < 0) continue;

        unsigned long key_bits[NBITS(KEY_MAX)] = {0};
        if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof(key_bits)), key_bits) >= 0) {
            if (TEST_BIT(KEY_VOLUMEUP, key_bits) ||
                TEST_BIT(KEY_VOLUMEDOWN, key_bits) ||
                TEST_BIT(KEY_POWER, key_bits)) {
                g_key_fds[g_key_count++] = fd;
                continue;
            }
        }
        close(fd);
    }
}

static void close_hardware_key_devices(void) {
    for (int i = 0; i < g_key_count; i++) {
        if (g_key_fds[i] >= 0) close(g_key_fds[i]);
    }
    g_key_count = 0;
}

static void unlock_touch(void) {
    if (g_touch_fd >= 0) {
        ioctl(g_touch_fd, EVIOCGRAB, 0);
        close(g_touch_fd);
        g_touch_fd = -1;
    }
    g_locked = false;
}

static bool lock_touch(bool delay_for_release, char *err_buf, size_t err_sz) {
    if (g_locked && g_touch_fd >= 0) {
        return true;
    }

    if (!find_touchscreen_device(g_touch_path, sizeof(g_touch_path), g_touch_name, sizeof(g_touch_name))) {
        snprintf(err_buf, err_sz, "Capacitive touchscreen not found");
        return false;
    }

    if (delay_for_release) {
        // Allow triggering finger tap to finish its UP event cleanly before grabbing
        usleep(100000);
    }

    int fd = open(g_touch_path, O_RDONLY | O_NONBLOCK);
    if (fd < 0) {
        snprintf(err_buf, err_sz, "open(%s) failed: %s", g_touch_path, strerror(errno));
        return false;
    }

    if (ioctl(fd, EVIOCGRAB, 1) < 0) {
        snprintf(err_buf, err_sz, "EVIOCGRAB failed: %s", strerror(errno));
        close(fd);
        return false;
    }

    // Drain any buffered events immediately
    struct input_event ev[32];
    while (read(fd, ev, sizeof(ev)) > 0) {}

    g_touch_fd = fd;
    g_locked = true;
    return true;
}

static void drain_touch_events(void) {
    if (g_touch_fd < 0) return;
    struct input_event ev[64];
    ssize_t n;
    while ((n = read(g_touch_fd, ev, sizeof(ev))) > 0) {
        // Discard all capacitive finger touch events while locked
    }
    if (n == 0 || (n < 0 && errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR)) {
        unlock_touch();
        char err[128];
        lock_touch(false, err, sizeof(err));
    }
}

static void process_key_device(int fd) {
    struct input_event ev[16];
    ssize_t n;
    while ((n = read(fd, ev, sizeof(ev))) > 0) {
        int count = (int)(n / (ssize_t)sizeof(struct input_event));
        for (int i = 0; i < count; i++) {
            if (ev[i].type == EV_KEY) {
                if (ev[i].code == KEY_VOLUMEUP) {
                    g_vol_up_pressed = (ev[i].value != 0);
                } else if (ev[i].code == KEY_VOLUMEDOWN) {
                    g_vol_down_pressed = (ev[i].value != 0);
                } else if (ev[i].code == KEY_POWER && ev[i].value == 1) {
                    // Failsafe #2: 3 rapid Power presses within 1.5s force-unlock touch
                    uint64_t t = now_ms();
                    g_power_times_ms[g_power_idx] = t;
                    g_power_idx = (g_power_idx + 1) % POWER_PANIC_COUNT;
                    uint64_t oldest = g_power_times_ms[g_power_idx];
                    if (oldest > 0 && (t - oldest) <= POWER_PANIC_WINDOW_MS && g_locked) {
                        unlock_touch();
                        memset(g_power_times_ms, 0, sizeof(g_power_times_ms));
                    }
                }

                // Failsafe #1: Volume Up + Volume Down held together force-unlock touch
                if (g_vol_up_pressed && g_vol_down_pressed && g_locked) {
                    unlock_touch();
                }
            }
        }
    }
}

static void handle_client(int client_fd) {
    struct timeval tv = {.tv_sec = 1, .tv_usec = 0};
    setsockopt(client_fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(client_fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));

    char buf[128] = {0};
    ssize_t n = read(client_fd, buf, sizeof(buf) - 1);
    if (n <= 0) {
        close(client_fd);
        return;
    }

    while (n > 0 && (buf[n - 1] == '\n' || buf[n - 1] == '\r' || buf[n - 1] == ' ')) {
        buf[--n] = '\0';
    }

    char resp[256] = {0};
    char err[128] = {0};

    if (strcmp(buf, "PING") == 0) {
        snprintf(resp, sizeof(resp), "PONG\n");
    } else if (strcmp(buf, "STATUS") == 0) {
        if (g_touch_name[0] == '\0') {
            find_touchscreen_device(g_touch_path, sizeof(g_touch_path), g_touch_name, sizeof(g_touch_name));
        }
        snprintf(resp, sizeof(resp), "%s %s\n", g_locked ? "LOCKED" : "UNLOCKED",
                 g_touch_name[0] ? g_touch_name : "unknown");
    } else if (strcmp(buf, "LOCK") == 0 || strcmp(buf, "LOCK_NOW") == 0) {
        bool delay = (strcmp(buf, "LOCK") == 0);
        if (lock_touch(delay, err, sizeof(err))) {
            snprintf(resp, sizeof(resp), "LOCKED %s\n", g_touch_name);
        } else {
            snprintf(resp, sizeof(resp), "ERROR %s\n", err);
        }
    } else if (strcmp(buf, "UNLOCK") == 0) {
        unlock_touch();
        snprintf(resp, sizeof(resp), "UNLOCKED %s\n", g_touch_name[0] ? g_touch_name : "unknown");
    } else if (strcmp(buf, "TOGGLE") == 0) {
        if (g_locked) {
            unlock_touch();
            snprintf(resp, sizeof(resp), "UNLOCKED %s\n", g_touch_name[0] ? g_touch_name : "unknown");
        } else {
            if (lock_touch(true, err, sizeof(err))) {
                snprintf(resp, sizeof(resp), "LOCKED %s\n", g_touch_name);
            } else {
                snprintf(resp, sizeof(resp), "ERROR %s\n", err);
            }
        }
    } else if (strcmp(buf, "QUIT") == 0) {
        unlock_touch();
        snprintf(resp, sizeof(resp), "BYE\n");
        g_running = 0;
    } else {
        snprintf(resp, sizeof(resp), "ERROR unknown_command\n");
    }

    (void)write(client_fd, resp, strlen(resp));
    close(client_fd);
}

static int daemonize_self(void) {
    pid_t pid = fork();
    if (pid < 0) return -1;
    if (pid > 0) _exit(0);

    if (setsid() < 0) return -1;

    pid = fork();
    if (pid < 0) return -1;
    if (pid > 0) _exit(0);

    umask(0);
    (void)chdir("/");

    int devnull = open("/dev/null", O_RDWR);
    if (devnull >= 0) {
        dup2(devnull, STDIN_FILENO);
        dup2(devnull, STDOUT_FILENO);
        dup2(devnull, STDERR_FILENO);
        if (devnull > STDERR_FILENO) close(devnull);
    }
    return 0;
}

static void write_pid_file(void) {
    FILE *f = fopen(PID_FILE, "w");
    if (f) {
        fprintf(f, "%d\n", (int)getpid());
        fclose(f);
    }
}

int main(int argc, char **argv) {
    bool run_as_daemon = false;
    for (int i = 1; i < argc; i++) {
        if (strcmp(argv[i], "--daemon") == 0 || strcmp(argv[i], "-d") == 0) {
            run_as_daemon = true;
        }
    }

    if (!find_touchscreen_device(g_touch_path, sizeof(g_touch_path), g_touch_name, sizeof(g_touch_name))) {
        fprintf(stderr, "touchlockd: capacitive touchscreen device not found\n");
        return 1;
    }

    int server_fd = socket(AF_INET, SOCK_STREAM, 0);
    if (server_fd < 0) {
        perror("socket");
        return 1;
    }

    int opt = 1;
    setsockopt(server_fd, SOL_SOCKET, SO_REUSEADDR, &opt, sizeof(opt));

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    addr.sin_port = htons(LISTEN_PORT);

    if (bind(server_fd, (struct sockaddr *)&addr, sizeof(addr)) < 0) {
        fprintf(stderr, "touchlockd: bind 127.0.0.1:%d failed: %s\n", LISTEN_PORT, strerror(errno));
        close(server_fd);
        return 1;
    }

    if (listen(server_fd, 8) < 0) {
        perror("listen");
        close(server_fd);
        return 1;
    }

    signal(SIGHUP, SIG_IGN);
    signal(SIGPIPE, SIG_IGN);

    if (run_as_daemon) {
        if (daemonize_self() < 0) {
            close(server_fd);
            return 1;
        }
    }

    signal(SIGHUP, SIG_IGN);
    signal(SIGINT, handle_signal);
    signal(SIGTERM, handle_signal);
    signal(SIGPIPE, SIG_IGN);

    write_pid_file();
    open_hardware_key_devices();

    while (g_running) {
        struct pollfd fds[MAX_POLL_FDS];
        int nfds = 0;

        int server_idx = nfds++;
        fds[server_idx].fd = server_fd;
        fds[server_idx].events = POLLIN;
        fds[server_idx].revents = 0;

        int touch_idx = -1;
        if (g_touch_fd >= 0) {
            touch_idx = nfds++;
            fds[touch_idx].fd = g_touch_fd;
            fds[touch_idx].events = POLLIN;
            fds[touch_idx].revents = 0;
        }

        int key_start_idx = nfds;
        for (int i = 0; i < g_key_count; i++) {
            fds[nfds].fd = g_key_fds[i];
            fds[nfds].events = POLLIN;
            fds[nfds].revents = 0;
            nfds++;
        }

        int ret = poll(fds, (nfds_t)nfds, 1000);
        if (ret < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (ret == 0) continue;

        if (touch_idx >= 0 && (fds[touch_idx].revents & (POLLIN | POLLERR | POLLHUP))) {
            drain_touch_events();
        }

        for (int i = 0; i < g_key_count; i++) {
            if (fds[key_start_idx + i].revents & POLLIN) {
                process_key_device(g_key_fds[i]);
            }
        }

        if (fds[server_idx].revents & POLLIN) {
            int client_fd = accept(server_fd, NULL, NULL);
            if (client_fd >= 0) {
                handle_client(client_fd);
            }
        }
    }

    unlock_touch();
    close_hardware_key_devices();
    close(server_fd);
    unlink(PID_FILE);
    return 0;
}
