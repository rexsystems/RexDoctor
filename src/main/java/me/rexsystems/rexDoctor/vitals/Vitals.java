package me.rexsystems.rexDoctor.vitals;

import java.util.List;

/**
 * Measurements of a running server.
 *
 * @param tps           the last 1, 5 and 15 minutes
 * @param msptAverage   average tick length, or -1 when it cannot be measured (Folia)
 * @param heapLive      memory still in use right after the last cleanup, or -1 when there was none yet
 * @param gcPauseShare  part of the uptime spent in memory cleanups, from 0 to 1
 * @param processCpu    CPU used by the server from 0 to 1, or -1 when unknown
 * @param systemCpu     CPU used by the whole machine from 0 to 1, or -1 when unknown
 * @param recentTicks   the length of the newest ticks in milliseconds, oldest first
 * @param memoryTotal   memory of the machine or container, or -1 when unknown
 */
public record Vitals(String server,
                     String minecraft,
                     String java,
                     boolean folia,
                     int players,
                     long uptimeMillis,
                     double[] tps,
                     double msptAverage,
                     double msptHigh,
                     double msptMax,
                     long heapUsed,
                     long heapLive,
                     long heapMax,
                     double gcPauseShare,
                     int cores,
                     double processCpu,
                     double systemCpu,
                     long memoryTotal,
                     long diskFree,
                     long diskTotal,
                     List<String> jvmArguments,
                     double[] recentTicks) {
}
