package com.wide.takeover;

import android.os.Bundle;
import java.util.List;

interface IShadeNotificationBridge {
    List<Bundle> getNotifications();
    boolean isConnected();
    boolean openNotification(String key);
    boolean dismissNotification(String key);
    boolean clearAll();
}
