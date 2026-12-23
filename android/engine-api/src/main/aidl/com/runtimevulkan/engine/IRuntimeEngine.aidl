package com.runtimevulkan.engine;

import android.view.Surface;

interface IRuntimeEngine {
    int apiVersion();
    String engineVersionName();
    int engineVersionCode();
    int patchRevision();
    String patchDate();
    boolean hotPatched();
    int vulkanApiVersion();
    float[] frameMetrics();
    String runtimeDiagnostics();
    String attachSurface(in Surface surface);
    void resizeSurface(int width, int height);
    void setScene(in float[] objects, in float[] camera);
    void detachSurface();
    boolean injectSurfaceLostForTest();
    boolean injectDeviceLostForTest();
    int processPssKb();
    void restartForHotUpdate();
}
