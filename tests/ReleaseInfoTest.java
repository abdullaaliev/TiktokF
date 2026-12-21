// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

public final class ReleaseInfoTest {
    private static int cases;
    private static void test(boolean ok) {
        ++cases;
        if(!ok) throw new AssertionError("case "+cases);
    }
    public static void main(String[] args) throws Exception {
        test(ReleaseInfo.valid(ReleaseInfo.VERSION));
        test(ReleaseInfo.FEED.equals("https://raw.githubusercontent.com/abdullaaliev/TiktokF/main/update-replacement.json"));
        String target="com.zhiliaoapp.musically", other="dev.tiktokf.android.fold";
        test(ReleaseInfo.accepts(target,target));
        test(!ReleaseInfo.accepts(target,other));
        test(!ReleaseInfo.accepts(other,target));
        test(!ReleaseInfo.accepts(other,other));
        test(!ReleaseInfo.accepts(target,null));
        test(!ReleaseInfo.accepts(null,target));
        test(ReleaseInfo.newer("1.10.0","1.9.9"));
        test(ReleaseInfo.newer("2.0.0","1.99.99"));
        test(ReleaseInfo.newer("1.0.10","1.0.9"));
        test(!ReleaseInfo.newer("1.1.1","1.2.0"));
        test(!ReleaseInfo.newer("1.2.0","1.2.0"));
        test(!ReleaseInfo.newer("1.2.1","invalid"));
        for(String invalid : Arrays.asList(null,"","/","1.2","v1.2.3","1.2.3/","1.2.3?token",
                "7.0.0#tag","1.2.3-rc0","10.0.0\n","2.1.0.5","001.1.2","900000.0.0","١.٢.٣","https://example.org")) {
            test(!ReleaseInfo.valid(invalid));
            try {ReleaseInfo.link(invalid);test(false);}
            catch (IllegalArgumentException expected) {test(true);}
        }
        test(ReleaseInfo.link("99999.0.0").equals(
            "https://github.com/abdullaaliev/TiktokF-releases/releases/tag/v99999.0.0"));
        long start=10*ReleaseInfo.DAY;
        test(!ReleaseInfo.due(false,0,start));
        test(ReleaseInfo.due(true,0,start));
        test(!ReleaseInfo.due(true,start,start));
        test(!ReleaseInfo.due(true,start,start+ReleaseInfo.DAY-1));
        test(ReleaseInfo.due(true,start,start+ReleaseInfo.DAY));
        test(!ReleaseInfo.due(false,start,start+2*ReleaseInfo.DAY));
        test(ReleaseInfo.due(true,start,start-1));
        test(ReleaseInfo.read(new ByteArrayInputStream(new byte[4096])).length()==4096);
        try {ReleaseInfo.read(new ByteArrayInputStream(new byte[4097]));test(false);}
        catch(IOException expected) {test(true);}
        System.out.println(cases+" checks passed");
    }
}
