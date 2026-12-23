package org.chromium.chrome.browser.subresource_filter;

import android.content.Context;

import org.jni_zero.JNINamespace;
import org.jni_zero.NativeMethods;

import org.chromium.base.ContextUtils;
import org.chromium.base.Log;
import org.chromium.base.task.PostTask;
import org.chromium.base.task.TaskTraits;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Gives the engine the ad and tracker lists that come with Search, once for every new set of lists. */
@JNINamespace("subresource_filter")
public class RulesetUpdater {
    private static final String TAG = "RulesetUpdater";
    private static final String LISTS = "search-@@LISTS@@";

    public static void init() {
        if (LISTS.equals(version())) return;
        PostTask.postTask(
                TaskTraits.BEST_EFFORT_MAY_BLOCK,
                () -> {
                    Context context = ContextUtils.getApplicationContext();
                    File file = new File(context.getCacheDir(), "search_ads");
                    try (InputStream in = context.getAssets().open("search_ads");
                            FileOutputStream out = new FileOutputStream(file)) {
                        byte[] buffer = new byte[1 << 16];
                        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
                    } catch (IOException e) {
                        Log.e(TAG, "The ad lists couldn't be unpacked", e);
                        return;
                    }
                    PostTask.postTask(
                            TaskTraits.UI_DEFAULT,
                            () -> RulesetUpdaterJni.get().update(LISTS, file.getPath()));
                });
    }

    /** Called when the languages change. The lists are the same for all of them. */
    public static void update(boolean ignoreVersionCheck) {}

    public static String version() {
        return RulesetUpdaterJni.get().version();
    }

    @NativeMethods
    interface Natives {
        void update(String unindexedContentVersion, String unindexedContentPath);

        String version();
    }
}
