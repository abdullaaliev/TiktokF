// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Only the project's numbered production releases are valid destinations. */
final class ReleaseInfo {
    static final String VERSION = "1.3.0";
    static final String FEED = "https://raw.githubusercontent.com/abdullaaliev/TiktokF/main/update-replacement.json";
    static final String PACKAGE = "com.zhiliaoapp.musically";
    static boolean accepts(String installed, String published) {
        return PACKAGE.equals(installed) && PACKAGE.equals(published);
    }
    private static final String RELEASES = "https://github.com/abdullaaliev/TiktokF-releases/releases/tag/v";
    private static final Pattern VERSION_FORMAT = Pattern.compile(
            "(?:0|[1-9][0-9]{0,4})(?:[.](?:0|[1-9][0-9]{0,4})){2}");
    static final long DAY = 24 * 60 * 60 * 1000L;
    static final int LIMIT = 4096;
    private ReleaseInfo() {}

    static boolean valid(String version) {
        return version != null && VERSION_FORMAT.matcher(version).matches();
    }

    static boolean newer(String candidate, String installed) {
        if (!valid(candidate) || !valid(installed)) return false;
        String[] a = candidate.split("[.]"), b = installed.split("[.]");
        for (int i=0; i<3; i++) {
            int diff = Integer.parseInt(a[i]) - Integer.parseInt(b[i]);
            if (diff!=0) return diff>0;
        }
        return false;
    }

    static String link(String candidate) {
        if (!newer(candidate, VERSION)) throw new IllegalArgumentException("Invalid release");
        return RELEASES + candidate;
    }

    static boolean due(boolean enabled, long attempt, long now) {
        return enabled && (attempt<=0 || now<attempt || now-attempt>=DAY);
    }

    static String read(InputStream stream) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        for (int n; (n=stream.read(buffer))!=-1;) {
            if (bytes.size()+n>LIMIT) throw new IOException("Oversized metadata");
            bytes.write(buffer,0,n);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
}
