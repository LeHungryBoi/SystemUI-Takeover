package com.wide.takeover;

import android.hardware.HardwareBuffer;

interface IRecentsSession {
    HardwareBuffer getTaskSnapshotBuffer(int taskId);
    byte[] getTaskSnapshotBytes(int taskId);
    boolean switchToTask(int taskId);
    boolean removeTask(int taskId);
    int clearAllTasks();
    String getDiagnosticsReport();
}
