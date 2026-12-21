// SPDX-License-Identifier: GPL-3.0-only
// Compile-only declarations for HushFeed 0.85.0. These classes never enter the application.
package app.morphe.extension.tiktok.download;
import android.content.Context;
import android.net.Uri;
import java.util.List;
class MediaCache {
    static native void reconcileAsync(Context context);
}
class QualityChoice {
    static class Option { Object pick; String label; }
    static native List<Option> options(Object video, Context context);
}
class QualitySelector {
    static native int heightOf(Object gear);
    static native long size(Object gear);
    static native int codec(Object gear);
}
class VideoDownloads {
    static Object AUTOMATIC;
    static native boolean startPicked(Object video, Context context, Object pick);
    static native boolean saving(String id);
}
class MediaFileWriter { static class Saved { Uri uri; } }
class SavedVideoArchive {
    static native void offer(MediaFileWriter.Saved saved,Runnable saveAgain,Runnable release);
}
class MediaJobScheduler {
    static class Job {}
    static native Job submit(String label,String key,int files,Runnable work,Runnable done);
    static native void said(String message);
}
class SaveNotice {
    static native void savedVideo(String message, MediaFileWriter.Saved saved);
    static native void saved(String message, MediaFileWriter.Saved saved);
}
