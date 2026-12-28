package com.wide.takeover;

import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
import com.wide.takeover.recents.RecentTaskItem;

interface IRecentsSession {
    HardwareBuffer getTaskSnapshotBuffer(int taskId);
    byte[] getTaskSnapshotBytes(int taskId);
    boolean switchToTask(int taskId);
    boolean removeTask(int taskId);
    int clearAllTasks();
    String getDiagnosticsReport();
    boolean switchToTaskWithBounds(int taskId, in Rect sourceBounds);
    boolean launchAppWithBounds(String packageName, in Rect sourceBounds);
    void updateHomeLayoutBounds(in Bundle iconBoundsBundle, in Rect firstRecentsCardBounds);
    void registerHomeCallback(IBinder callback);
    List<RecentTaskItem> refreshRecentTasks();
    void updateRecentsCardBounds(in Bundle cardBoundsByTaskId);
    void reportHomeMode(int mode);
}
