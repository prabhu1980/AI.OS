// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aios.mobile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keep general firmware logs private. Only a complete, bounded counter line is public. */
final class JobReport {
    private static final Pattern COUNTS = Pattern.compile(
            "(?:\\A|\\n)(AIOS jobs account=(?:[0-9]|1[0-4])/14 phone=[0-4]/4 speech=[0-4]/4 games=[0-2]/2)\\r?\\n");
    private JobReport() {}

    static String read(InputStream log) throws IOException {
        byte[] data = new byte[16384];
        int used = 0;
        while (used < data.length) {
            int size = log.read(data, used, data.length - used);
            if (size <= 0) break;
            used += size;
        }
        Matcher match = COUNTS.matcher(new String(data, 0, used, StandardCharsets.US_ASCII));
        return match.find() ? match.group(1) : null;
    }
}
