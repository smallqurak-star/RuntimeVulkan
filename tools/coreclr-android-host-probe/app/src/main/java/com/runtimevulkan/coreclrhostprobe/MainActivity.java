package com.runtimevulkan.coreclrhostprobe;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class MainActivity extends Activity {
    static {
        System.loadLibrary("coreclr_host_probe");
    }

    private TextView statusView;

    private native String runCoreClr(String runtimeRoot, String appDirectory, String nativeLibraryDirectory);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        statusView = new TextView(this);
        statusView.setText("Preparing isolated CoreCLR test...");
        statusView.setTextSize(18.0f);
        setContentView(statusView);

        new Thread(() -> {
            try {
                File runtimeRoot = new File(getFilesDir(), "runtime/android-arm64");
                File appDirectory = new File(getFilesDir(), "app");
                copyAssets("runtime/android-arm64", runtimeRoot);
                copyAssets("app", appDirectory);
                String result = runCoreClr(runtimeRoot.getAbsolutePath(), appDirectory.getAbsolutePath(),
                        new File(runtimeRoot, "native").getAbsolutePath());
                showResult(result);
            } catch (Throwable error) {
                showResult(error.toString());
            }
        }, "coreclr-host-probe").start();
    }

    private void copyAssets(String assetPath, File destination) throws IOException {
        String[] children = getAssets().list(assetPath);
        if (children != null && children.length > 0) {
            if (!destination.isDirectory() && !destination.mkdirs()) {
                throw new IOException("Cannot create " + destination);
            }
            for (String child : children) {
                copyAssets(assetPath + "/" + child, new File(destination, child));
            }
            return;
        }

        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        try (InputStream input = getAssets().open(assetPath);
             OutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }
        }
    }

    private void showResult(String result) {
        runOnUiThread(() -> statusView.setText(result));
    }
}
