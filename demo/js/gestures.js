// 指针手势识别：底部两段上滑（App 内短滑回桌面/二段进最近任务；最近任务内短滑与长滑都关最近任务回桌面）、左右边缘横滑、桌面横滑换页。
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
            } else if (scene.state.mode === "home" && pt.y < H - 95) {
                gesture = { kind: "pager", sx: pt.x, sy: pt.y, active: false, pointerId: e.pointerId };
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
            } else if (gesture.kind === "pager") {
                if (!gesture.active && Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.25) {
                    gesture.active = true;
                    root.dataset.gestureSuppress = "1";
                    try { root.setPointerCapture(e.pointerId); } catch (_) {}
                    animator.beginHomePageDrag();
                }
                if (gesture.active) {
                    e.preventDefault();
                    animator.updateHomePageDrag(dx);
                }
            }
        });

        function finish(e, cancelled) {
            if (!gesture || gesture.pointerId !== e.pointerId) return;
            const g = gesture;
            gesture = null;
            setTimeout(() => { root.dataset.gestureSuppress = "0"; }, 50);

            if (g.kind === "edge") {
                if (g.active) {
                    const pt = localPoint(e);
                    const inward = Math.max(0, g.side === "left" ? pt.x - g.sx : g.sx - pt.x);
                    const pct = (inward / W) * 100;
                    const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
                    animator.executeEdgeRelease(!cancelled && pct >= threshold, pct);
                }
            } else if (g.kind === "pager") {
                if (g.active) {
                    const pt = localPoint(e);
                    animator.finishHomePageDrag(cancelled ? 0 : pt.x - g.sx);
                }
            } else if (g.kind === "bottom") {
                const pt = localPoint(e);
                const up = g.sy - pt.y;
                const recentsPx = animator.arrowMaxDrag();
                const inkOn = store.get("recents_arrow_feedback_enabled");
                if (cancelled) {
                    if (g.active && inkOn) animator.cancelArrow();
                    return;
                }
                if (scene.state.mode === "recents") {
                    // 短点底部、短上滑、二段绿箭长滑：统一关闭最近任务回桌面（带动画）
                    animator.commitBottomInRecents();
                } else if (g.active) {
                    if (up < 12) {
                        if (inkOn) animator.cancelArrow();
                    } else if (up >= recentsPx) {
                        // 第二段长上滑：收墨回桌面
                        if (inkOn) animator.commitInkToHome();
                        else animator.closeToHome();
                    } else {
                        // 第一段短上滑：进入最近任务
                        animator.commitArrowToRecents();
                    }
                } else if (Math.hypot(pt.x - g.sx, up) < 12 && scene.state.mode === "app") {
                    // 短点底部横条：关 App 回桌面
                    animator.closeToHome();
                }
            }
        }

        root.addEventListener("pointerup", (e) => finish(e, false));
        root.addEventListener("pointercancel", (e) => finish(e, true));
    };
})();
