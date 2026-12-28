// 指针手势识别：底部两段上滑（第一段回桌面、过第二段阈值进最近任务）+ 左右边缘横滑。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    TD.attachGestures = function (scene, store, animator) {
        const root = scene.el.root;
        const W = scene.W, H = scene.H;
        let gesture = null;

        function localPoint(e) {
            const r = root.getBoundingClientRect();
            const scale = r.width / W || 1;
            return { x: (e.clientX - r.left) / scale, y: (e.clientY - r.top) / scale };
        }

        root.addEventListener("pointerdown", (e) => {
            if (gesture && gesture.active) return;
            if (e.target.closest(".rc-close") || e.target.closest("#btnClearAll")) return;
            const pt = localPoint(e);
            const isEdge = store.get("long_swipe_back_enabled") && (pt.x <= 26 || pt.x >= W - 26) && pt.y > 60 && pt.y < H - 50;
            const isBottom = pt.y >= H - 34;
            if (isEdge) {
                gesture = { kind: "edge", side: pt.x <= 26 ? "left" : "right", sx: pt.x, sy: pt.y, active: false, pointerId: e.pointerId };
            } else if (isBottom) {
                gesture = { kind: "bottom", sx: pt.x, sy: pt.y, active: false, pointerId: e.pointerId };
            }
        });

        root.addEventListener("pointermove", (e) => {
            if (!gesture || gesture.pointerId !== e.pointerId) return;
            const pt = localPoint(e);
            const dx = pt.x - gesture.sx;
            const dy = pt.y - gesture.sy;

            if (gesture.kind === "edge") {
                const inward = gesture.side === "left" ? dx : -dx;
                if (!gesture.active && inward > 10 && Math.abs(inward) > Math.abs(dy) * 1.1) {
                    gesture.active = true;
                    root.dataset.gestureSuppress = "1";
                    try { root.setPointerCapture(e.pointerId); } catch (_) {}
                }
                if (gesture.active) {
                    e.preventDefault();
                    animator.updateEdgeHud(gesture.side, Math.max(0, inward), gesture.sy);
                }
            } else if (gesture.kind === "bottom") {
                const up = -dy;
                const inkOn = store.get("recents_arrow_feedback_enabled");
                if (!gesture.active && up > 12 && up > Math.abs(dx) * 1.1) {
                    gesture.active = true;
                    root.dataset.gestureSuppress = "1";
                    try { root.setPointerCapture(e.pointerId); } catch (_) {}
                    if (inkOn) animator.beginArrow();
                }
                if (gesture.active && inkOn) {
                    e.preventDefault();
                    animator.updateArrowDrag(Math.max(0, up), animator.arrowMaxDrag());
                }
            }
        });

        function finish(e, cancelled) {
            if (!gesture || gesture.pointerId !== e.pointerId) return;
            const g = gesture;
            gesture = null;
            setTimeout(() => { root.dataset.gestureSuppress = "0"; }, 40);

            if (g.kind === "edge") {
                if (g.active) {
                    const pt = localPoint(e);
                    const inward = Math.max(0, g.side === "left" ? pt.x - g.sx : g.sx - pt.x);
                    const pct = (inward / W) * 100;
                    const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
                    animator.executeEdgeRelease(!cancelled && pct >= threshold, pct);
                }
            } else if (g.kind === "bottom") {
                const pt = localPoint(e);
                const up = g.sy - pt.y;
                if (g.active) {
                    const recentsPx = animator.arrowMaxDrag();
                    const inkOn = store.get("recents_arrow_feedback_enabled");
                    if (cancelled || up < 12) {
                        if (inkOn) animator.cancelArrow();
                    } else if (up >= recentsPx) {
                        animator.commitArrowToRecents();
                    } else {
                        if (inkOn) animator.commitInkToHome();
                        else animator.closeToHome();
                    }
                } else if (!cancelled && Math.hypot(pt.x - g.sx, up) < 12) {
                    // 短点底部横条：回桌面
                    if (scene.state.mode === "app") animator.closeToHome();
                    else if (scene.state.mode === "recents") { scene.showHome(); scene.toast("返回桌面"); }
                }
            }
        }

        root.addEventListener("pointerup", (e) => finish(e, false));
        root.addEventListener("pointercancel", (e) => finish(e, true));
    };
})();
