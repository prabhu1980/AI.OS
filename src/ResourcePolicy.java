// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

/** Pure decisions for iPhone boot and foreground presentation. Inputs use Android thermal status codes. */
final class ResourcePolicy {
    static final String ADAPTIVE = "adaptive", RESPONSIVE = "responsive", MANUAL = "manual";
    private static final long GIB = 1L << 30;
    private static final int MODERATE = 2, SEVERE = 3;

    final boolean reduceScale;
    final int capHz; // Zero delegates to the guest's automatic rate.
    final String reason;

    private ResourcePolicy(boolean reduceScale, int capHz, String reason) {
        this.reduceScale = reduceScale;
        this.capHz = capHz;
        this.reason = reason;
    }

    static String normalize(String mode) {
        return MANUAL.equals(mode) || RESPONSIVE.equals(mode) ? mode : ADAPTIVE;
    }

    /** Upper bound on the existing Android layer/window request. Never raise the guest's rate. */
    static int liveRate(String mode, int requested, int thermal) {
        if (MANUAL.equals(mode) || requested <= 0 || thermal < MODERATE) return requested;
        return Math.min(requested, thermal >= SEVERE ? 30 : 60);
    }

    /** The lower-latency path is opt-in. Unknown thermal conditions retain normal batching. */
    static boolean lowLatency(String mode, boolean foreground, boolean saver, int thermal) {
        return RESPONSIVE.equals(mode) && foreground && !saver && thermal >= 0 && thermal < MODERATE;
    }

    static ResourcePolicy decide(String mode, long total, long available, long threshold,
                                 boolean lowMemory, boolean saver, int thermal) {
        if (MANUAL.equals(mode)) return new ResourcePolicy(false, 0, "Runtime settings");
        if (thermal >= SEVERE) return new ResourcePolicy(true, 30, "High heat");
        if (lowMemory || (total > 0 && available <= threshold))
            return new ResourcePolicy(true, 30, "Low memory");
        if (thermal >= MODERATE) return new ResourcePolicy(true, 60, "Thermal limit");
        if (saver) return new ResourcePolicy(true, 60, "Battery saver");
        if (total <= 0) return new ResourcePolicy(true, 60, "RAM status unavailable");

        // Initial tuning targets, not guaranteed guest memory requirements. Leave
        // Android's low-memory threshold untouched. Never allocate a reserve.
        long margin = Math.max(2 * GIB, Math.min(3 * GIB, total / 4));
        if (available - Math.max(0, threshold) < margin)
            return new ResourcePolicy(true, 60, "Limited free RAM");
        // At fixed logical width, 2x renders 4/9 of the pixels of 3x.
        if (RESPONSIVE.equals(mode)) return new ResourcePolicy(true, 0, "Fewer pixels");
        return new ResourcePolicy(false, 0, "");
    }

    int scale(int requested) {
        return reduceScale ? 2 : requested;
    }

    int refresh(int requested) {
        if (capHz == 0) return requested;
        return requested == 0 ? capHz : Math.min(requested, capHz);
    }
}
