const timeFormat = new Intl.DateTimeFormat("de-DE", {
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
});

/**
 * Normalizes raw timestamps from backend (which use System.nanoTime() or epoch millis)
 * into a standard format for sorting and display.
 */
export function normalizeTimestamp(rawTimestamp: number): number {
    if (!rawTimestamp || isNaN(rawTimestamp)) return Date.now();

    // If it's in nanoseconds (System.nanoTime, e.g. > 1e13), convert to milliseconds
    if (rawTimestamp > 1e13) {
        return Math.floor(rawTimestamp / 1_000_000);
    }

    return rawTimestamp;
}

/**
 * Formats timestamps (nanoseconds or milliseconds) into a clean, human-readable time string.
 */
export function formatTimeStr(rawTimestamp: number): string {
    if (!rawTimestamp || isNaN(rawTimestamp)) return "--:--:--";

    const ms = normalizeTimestamp(rawTimestamp);

    // If it's epoch milliseconds (> 1.5 trillion, i.e. 2020+)
    if (ms > 1.5e12) {
        const date = new Date(ms);

        return isNaN(date.getTime()) ? "Invalid Date" : timeFormat.format(date);
    }

    // If it's relative uptime ms from System.nanoTime()
    const totalSeconds = Math.floor(ms / 1000);
    const hours = Math.floor(totalSeconds / 3600) % 24;
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;
    const pad = (n: number) => n.toString().padStart(2, "0");

    return `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`;
}
