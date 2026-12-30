/* SPDX-License-Identifier: GPL-2.0-or-later
 * ASL: expose live compatibility snapshots only for Android-restricted files.
 * The tracer serializes open entries. Each session owns its bindings.
 */
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/sysinfo.h>
#include <time.h>
#include <unistd.h>
#include "path/proc.h"
#include "path/binding.h"
#include "path/temp.h"

enum { STAT, UPTIME, LOADAVG, COUNT };
static const char *const guest[COUNT] = { "/proc/stat", "/proc/uptime", "/proc/loadavg" };
static const char *snapshot[COUNT];

/* cpuidle reports microseconds, excluding suspend. It cannot distinguish
 * user from kernel activity. Keep the CPU time base advancing even when
 * Android hides idle counters, without attributing unobserved work. */
static long long idle_ticks(int cpu, long hz, long long elapsed)
{
	long long us = 0;
	for (int state = 0; ; state++) {
		char path[128];
		long long value;
		snprintf(path, sizeof(path),
			"/sys/devices/system/cpu/cpu%d/cpuidle/state%d/time", cpu, state);
		FILE *file = fopen(path, "r");
		if (!file) {
			if (!state || errno != ENOENT)
				return elapsed;
			break;
		}
		int ok = fscanf(file, "%lld", &value);
		fclose(file);
		if (ok != 1 || value < 0)
			return elapsed;
		us += value;
	}
	long long ticks = us * hz / 1000000;
	return ticks < elapsed ? ticks : elapsed;
}

static int render(FILE *out, int kind)
{
	if (kind == LOADAVG) {
		struct sysinfo info;
		if (sysinfo(&info) != 0)
			return -1;
		/* sysinfo does not provide the runnable count or last PID. */
		fprintf(out, "%.2f %.2f %.2f\n", info.loads[0] / 65536.0,
			info.loads[1] / 65536.0, info.loads[2] / 65536.0);
		return 0;
	}

	struct timespec boot, awake, now;
	long hz = sysconf(_SC_CLK_TCK);
	long count = sysconf(_SC_NPROCESSORS_CONF);
	if (hz <= 0 || count <= 0 || count > 4096 ||
	    clock_gettime(CLOCK_BOOTTIME, &boot) ||
	    clock_gettime(CLOCK_MONOTONIC, &awake) ||
	    clock_gettime(CLOCK_REALTIME, &now))
		return -1;

	long long elapsed = awake.tv_sec * hz + awake.tv_nsec * hz / 1000000000;
	/* A core may report a whole idle interval only after waking up.
	 * Prevent that delayed report from making either counter go backwards. */
	static struct counters { long long busy, idle; } *previous;
	static long capacity;
	if (capacity < count) {
		struct counters *next = calloc(count, sizeof(*next));
		if (!next)
			return -1;
		if (previous)
			memcpy(next, previous, capacity * sizeof(*next));
		free(previous);
		previous = next;
		capacity = count;
	}
	long long total = 0;
	for (int i = 0; i < count; i++) {
		long long idle = idle_ticks(i, hz, elapsed);
		if (idle < previous[i].idle)
			idle = previous[i].idle;
		if (idle > elapsed - previous[i].busy)
			idle = elapsed - previous[i].busy;
		previous[i] = (struct counters){ elapsed - idle, idle };
		total += idle;
	}
	if (kind == UPTIME) {
		fprintf(out, "%.2f %.2f\n", boot.tv_sec + boot.tv_nsec / 1e9, (double)total / hz);
		return 0;
	}
	fprintf(out, "cpu  %lld 0 0 %lld 0 0 0 0 0 0\n", elapsed * count - total, total);
	for (int i = 0; i < count; i++)
		fprintf(out, "cpu%d %lld 0 0 %lld 0 0 0 0 0 0\n", i, previous[i].busy, previous[i].idle);
	fprintf(out, "btime %lld\n", (long long)(now.tv_sec - boot.tv_sec - (now.tv_nsec < boot.tv_nsec)));
	return 0;
}

void bind_proc_stats(Tracee *tracee)
{
	for (int i = 0; i < COUNT; i++) {
		int fd = open(guest[i], O_RDONLY | O_CLOEXEC);
		if (fd >= 0) {
			close(fd);
			continue;
		}
		if (errno != EACCES && errno != EPERM)
			continue;
		snapshot[i] = create_temp_file(NULL, "asl-proc");
		if (snapshot[i])
			new_binding(tracee, snapshot[i], guest[i], true);
	}
}

int refresh_proc_stats(const char *path, int flags)
{
	for (int i = 0; i < COUNT; i++) {
		if (!snapshot[i] || strcmp(path, snapshot[i]))
			continue;
		if (flags & (O_ACCMODE | O_TRUNC))
			return -EACCES;

		/* Publish a complete snapshot without changing earlier readers' data. */
		char tmp[PATH_MAX];
		if (snprintf(tmp, sizeof(tmp), "%s.XXXXXX", path) >= (int)sizeof(tmp))
			return -ENAMETOOLONG;
		int fd = mkstemp(tmp);
		if (fd < 0)
			return -errno;
		FILE *out = fdopen(fd, "w");
		if (out) {
			int ok = render(out, i) == 0 && !ferror(out);
			if (fclose(out) == 0 && ok && rename(tmp, path) == 0)
				return 0;
		} else {
			close(fd);
		}
		unlink(tmp);
		return -EIO;
	}
	return 0;
}
