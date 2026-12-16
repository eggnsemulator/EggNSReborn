// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

// Records a crash of the emulator core (a signal in host code) to a small text file, so the app
// can show it on the next launch. The emulator log is written in the background and loses its
// last lines when the process dies, so without this a native crash looks like the app simply
// closing. A process that Android kills for memory gets SIGKILL and leaves no report, which tells
// the two apart.
//
// Installed before the CPU backends install theirs (Dynarmic when the game process is made, NCE
// when its cores start), so they still see every signal first and only pass on the ones they
// cannot handle, which are real crashes.

#include <atomic>
#include <cstring>
#include <string>

#include <dlfcn.h>
#include <fcntl.h>
#include <signal.h>
#include <sys/prctl.h>
#include <ucontext.h>
#include <unistd.h>

#include "native_crash.h"

namespace {

constexpr int Signals[] = {SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT};

char g_report_path[512]{};
struct sigaction g_previous[NSIG]{};
std::atomic_flag g_handling = ATOMIC_FLAG_INIT;

class Writer {
public:
    explicit Writer(int fd) : m_fd{fd} {}

    Writer& Text(const char* text) {
        if (text) {
            Write(text, std::strlen(text));
        }
        return *this;
    }

    Writer& Hex(unsigned long long value) {
        char buffer[19];
        buffer[0] = '0';
        buffer[1] = 'x';
        for (int i = 0; i < 16; i++) {
            const unsigned digit = (value >> ((15 - i) * 4)) & 0xF;
            buffer[2 + i] = static_cast<char>(digit < 10 ? '0' + digit : 'a' + digit - 10);
        }
        Write(buffer, 18);
        return *this;
    }

    Writer& Dec(long long value) {
        char buffer[24];
        int length = 0;
        const bool negative = value < 0;
        unsigned long long magnitude =
            negative ? static_cast<unsigned long long>(-value) : static_cast<unsigned long long>(value);
        do {
            buffer[sizeof(buffer) - 1 - length++] = static_cast<char>('0' + magnitude % 10);
            magnitude /= 10;
        } while (magnitude != 0);
        if (negative) {
            buffer[sizeof(buffer) - 1 - length++] = '-';
        }
        Write(buffer + sizeof(buffer) - length, length);
        return *this;
    }

    // "libyuzu-android.so+0x1234 (Symbol)" for an address in a loaded library.
    Writer& Location(unsigned long long address) {
        Hex(address);
        Dl_info info{};
        if (address != 0 && dladdr(reinterpret_cast<void*>(address), &info) != 0 &&
            info.dli_fname != nullptr) {
            const char* name = std::strrchr(info.dli_fname, '/');
            Text("  ").Text(name ? name + 1 : info.dli_fname).Text("+");
            Hex(address - reinterpret_cast<unsigned long long>(info.dli_fbase));
            if (info.dli_sname != nullptr) {
                Text(" (").Text(info.dli_sname).Text(")");
            }
        }
        return *this;
    }

private:
    void Write(const char* data, size_t length) {
        while (length > 0) {
            const ssize_t written = write(m_fd, data, length);
            if (written <= 0) {
                return;
            }
            data += written;
            length -= static_cast<size_t>(written);
        }
    }

    int m_fd;
};

const char* SignalName(int sig) {
    switch (sig) {
    case SIGSEGV:
        return "SIGSEGV (invalid memory access)";
    case SIGBUS:
        return "SIGBUS (bus error)";
    case SIGILL:
        return "SIGILL (illegal instruction)";
    case SIGFPE:
        return "SIGFPE (arithmetic error)";
    case SIGABRT:
        return "SIGABRT (abort)";
    default:
        return "signal";
    }
}

void WriteReport(int sig, siginfo_t* info, void* raw_context) {
    const int fd = open(g_report_path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd < 0) {
        return;
    }
    Writer out{fd};

    char thread_name[17]{};
    prctl(PR_GET_NAME, thread_name, 0, 0, 0);

    out.Text("Native crash in the emulator core\n");
    out.Text("Signal: ").Text(SignalName(sig)).Text(", code ").Dec(info ? info->si_code : 0).Text("\n");
    out.Text("Thread: ").Text(thread_name).Text(" (tid ").Dec(gettid()).Text(")\n");
    if (info && sig != SIGABRT) {
        out.Text("Fault address: ").Hex(reinterpret_cast<unsigned long long>(info->si_addr)).Text("\n");
    }
#if defined(__aarch64__)
    if (raw_context) {
        const auto& mc = static_cast<ucontext_t*>(raw_context)->uc_mcontext;
        out.Text("PC: ").Location(mc.pc).Text("\n");
        out.Text("LR: ").Location(mc.regs[30]).Text("\n");
        out.Text("SP: ").Hex(mc.sp).Text("\n");
        for (int i = 0; i < 30; i += 2) {
            out.Text(i < 10 ? "X0" : "X").Dec(i).Text("=").Hex(mc.regs[i]);
            out.Text(i + 1 < 10 ? "  X0" : "  X").Dec(i + 1).Text("=").Hex(mc.regs[i + 1]).Text("\n");
        }
    }
#endif
    close(fd);
}

void PassOn(int sig, siginfo_t* info, void* raw_context) {
    const struct sigaction& previous = g_previous[sig];
    if (previous.sa_flags & SA_SIGINFO) {
        if (previous.sa_sigaction != nullptr) {
            previous.sa_sigaction(sig, info, raw_context);
            return;
        }
    } else if (previous.sa_handler != SIG_DFL && previous.sa_handler != SIG_IGN &&
               previous.sa_handler != nullptr) {
        previous.sa_handler(sig);
        return;
    }
    // Default action: put it back and let the signal happen again, which ends the process the
    // way it would have without this handler (and still gives Android its own crash report).
    struct sigaction default_action {};
    default_action.sa_handler = SIG_DFL;
    sigemptyset(&default_action.sa_mask);
    sigaction(sig, &default_action, nullptr);
    if (sig == SIGABRT || (info != nullptr && info->si_code <= 0)) {
        raise(sig);
    }
}

void Handler(int sig, siginfo_t* info, void* raw_context) {
    if (!g_handling.test_and_set()) {
        WriteReport(sig, info, raw_context);
    }
    PassOn(sig, info, raw_context);
}

} // namespace

namespace EggNS {

void InstallNativeCrashRecorder(const std::string& report_path) {
    static std::atomic_flag installed = ATOMIC_FLAG_INIT;
    if (report_path.empty() || report_path.size() >= sizeof(g_report_path) ||
        installed.test_and_set()) {
        return;
    }
    std::memcpy(g_report_path, report_path.c_str(), report_path.size() + 1);

    for (const int sig : Signals) {
        struct sigaction action {};
        action.sa_sigaction = &Handler;
        action.sa_flags = SA_SIGINFO | SA_ONSTACK;
        sigemptyset(&action.sa_mask);
        sigaction(sig, &action, &g_previous[sig]);
    }
}

} // namespace EggNS
