package com.wide.takeover;

oneway interface IHomeTransitionCallback {
    void onScrubStart(int targetMode);
    void onScrubProgress(float progress, float dragDxPx, float dragDyPx);
    void onScrubSettle(int outcome);
}
