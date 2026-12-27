// 动画引擎：外层壳开关、预设对比、底部箭头拖动与窗口缩进网格卡片、边缘长滑 HUD 与动作执行。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    TD.createAnimator = function (scene, store) {
        const { el } = scene;
        const { W, H, SCREEN_RADIUS } = scene;
        const fullBounds = TD.morph.bounds(0, 0, W, H);
        let token = 0;
        let slowFactor = 1;
        const nextToken = () => ++token;
        const isCurrent = (t) => t === token;

        function run(durationMs, onFrame) {
            const my = nextToken();
            const scaledDuration = Math.max(40, durationMs * slowFactor);
            return new Promise((resolve) => {
                const start = performance.now();
                function step(now) {
                    if (!isCurrent(my)) { resolve(false); return; }
                    const p = Math.min(1, (now - start) / scaledDuration);
                    onFrame(p);
                    if (p < 1) requestAnimationFrame(step);
                    else resolve(true);
                }
                requestAnimationFrame(step);
            });
        }

        // 立即取消正在播放的时间线（不推进最后一帧）
        function cancelAll() {
            token++;
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            el.arrowChip.style.opacity = "0";
            el.arrowHint.style.opacity = "0";
            el.layerHome.style.transform = "";
            el.layerHome.style.display = "block";
        }

        function prepareShell(appId, withSnapshot) {
            el.shellOuter.style.transformOrigin = "0 0";
            el.shellOverlay.style.opacity = "1";
            const app = TD.apps.byId(appId);
            el.shellBg.innerHTML = "";
            el.shellBg.style.background = app.bg;
            el.shellBg.style.width = "100%";
            el.shellBg.style.height = "100%";
            el.shellFg.innerHTML = TD.icons.fg(appId);
            el.shellSnap.style.display = withSnapshot ? "block" : "none";
            el.shellSnap.innerHTML = withSnapshot ? TD.apps.renderScreen(appId) : "";
            el.shellLive.innerHTML = TD.apps.renderScreen(appId);
            el.shellOverlay.style.display = "block";
            el.shellOuter.style.opacity = "1";
        }

        function applyFrame(f) {
            el.shellOuter.style.left = "0px";
            el.shellOuter.style.top = "0px";
            el.shellOuter.style.width = f.shellWidth + "px";
            el.shellOuter.style.height = f.shellHeight + "px";
            el.shellOuter.style.transform = `translate3d(${f.shellLeft}px, ${f.shellTop}px, 0)`;
            el.shellOuter.style.borderRadius = f.shellCornerRadiusPx + "px";
            el.shellOuter.style.clipPath = `inset(0px round ${f.shellCornerRadiusPx}px)`;

            const sx = f.innerWidth / W;
            const lx = f.innerLeft - f.shellLeft;
            const ly = f.innerTop - f.shellTop;
            const innerTf = `translate3d(${lx}px, ${ly}px, 0) scale(${sx})`;

            el.shellLive.style.width = W + "px";
            el.shellLive.style.height = H + "px";
            el.shellLive.style.transform = innerTf;
            el.shellLive.style.opacity = f.liveAlpha;

            if (el.shellSnap.style.display !== "none") {
                el.shellSnap.style.width = W + "px";
                el.shellSnap.style.height = H + "px";
                el.shellSnap.style.transform = innerTf;
                el.shellSnap.style.opacity = f.snapshotAlpha;
            }
            el.shellBg.style.opacity = f.iconBgAlpha;

            el.shellFg.style.width = f.fgSidePx + "px";
            el.shellFg.style.height = f.fgSidePx + "px";
            el.shellFg.style.transform = `translate3d(${f.fgCenterX - f.shellLeft - f.fgSidePx / 2}px, ${f.fgCenterY - f.shellTop - f.fgSidePx / 2}px, 0)`;
            el.shellFg.style.opacity = f.fgAlpha;
        }

        function openDuration() { return Number(store.get("app_transition_duration_ms")) || 380; }

        // 非 Default 预设的轻量对比演示（Classic / iPhone / Windows Phone）
        async function playPreset(appId, opening, iconBounds) {
            const style = store.get("app_transition_style");
            const dur = openDuration();
            const icon = iconBounds || TD.morph.fallbackIconAnchor(fullBounds);
            prepareShell(appId, false);
            el.shellOuter.style.transformOrigin = "center center";
            el.shellBg.style.opacity = "0";
            el.shellFg.style.opacity = "0";
            el.shellSnap.style.display = "none";
            el.shellLive.style.opacity = "1";
            el.shellLive.style.width = W + "px";
            el.shellLive.style.height = H + "px";
            el.shellLive.style.transform = "none";
            el.shellOuter.style.width = W + "px";
            el.shellOuter.style.height = H + "px";
            el.shellOuter.style.borderRadius = "28px";
            el.shellOuter.style.clipPath = "inset(0px round 28px)";

            const ok = await run(dur, (p) => {
                let scale, alpha = 1, rotate = 0, ry = 0, cx, cy;
                const t = opening ? p : 1 - p;
                if (style === "classic") {
                    scale = TD.morph.lerp(0.18, 1, t);
                    rotate = (1 - t) * Number(store.get("app_transition_rotation_degrees")) * (opening ? -1 : 1);
                } else if (style === "iphone") {
                    const s = 1 - Math.exp(-6.5 * t) * Math.cos(11 * t);
                    scale = TD.morph.lerp(0.28, 1, s);
                } else {
                    scale = TD.morph.lerp(0.55, 1, t);
                    ry = (1 - t) * (opening ? -65 : 65);
                }
                cx = TD.morph.lerp(fullBounds.centerX, icon.centerX, 1 - t);
                cy = TD.morph.lerp(fullBounds.centerY, icon.centerY, 1 - t);
                alpha = style === "windows_phone" ? 1 : TD.morph.clamp01(t * 2.4);
                el.shellOuter.style.transform = `translate3d(${cx - W / 2}px, ${cy - H / 2}px, 0) rotate(${rotate}deg) rotateY(${ry}deg) scale(${scale})`;
                el.shellOverlay.style.opacity = alpha;
            });
            el.shellOverlay.style.opacity = "1";
            el.shellOverlay.style.display = "none";
            el.shellOuter.style.transformOrigin = "0 0";
            if (ok) {
                if (opening) scene.showSettledApp(appId); else scene.showHome();
            }
            return ok;
        }

        async function openFromIcon(appId, iconRectOverride) {
            const style = store.get("app_transition_style");
            const icon = iconRectOverride || scene.iconRect(appId) || TD.morph.fallbackIconAnchor(fullBounds);
            if (!store.get("app_transition_scale_rotate_enabled")) {
                scene.showSettledApp(appId);
                scene.toast("过渡开关已关闭：直接打开 " + TD.apps.nameOf(appId));
                return;
            }
            if (style !== "default") {
                await playPreset(appId, true, icon);
                return;
            }
            el.layerAppSettled.style.display = "none";
            el.layerRecents.style.display = "none";
            el.layerHome.style.display = "block";
            const hasSnap = !!store.get("demo_use_snapshot");
            const innerStart = Number(store.get("demo_inner_start_scale")) || 0.66;
            prepareShell(appId, hasSnap);
            const ok = await run(openDuration(), (p) => {
                applyFrame(TD.morph.computeOpen(p, icon, fullBounds, SCREEN_RADIUS, hasSnap, innerStart));
                const sec = TD.morph.lerp(1, 0.92, TD.morph.smoothRamp(p));
                el.layerHome.style.transform = `scale(${sec})`;
            });
            if (!ok) return;
            scene.showSettledApp(appId);
            scene.toast("打开 " + TD.apps.nameOf(appId));
        }

        async function openFromCard(appId) {
            // 从网格卡片点开：以卡片预览矩形为起始壳放大到全屏（外层壳约束内层等比展开）
            const cardR = scene.cardRect(appId);
            if (!cardR) { openFromIcon(appId); return; }
            const style = store.get("app_transition_style");
            if (style !== "default" || !store.get("app_transition_scale_rotate_enabled")) {
                openFromIcon(appId); return;
            }
            el.layerRecents.style.display = "none";
            el.layerAppSettled.style.display = "none";
            const hasSnap = false;
            prepareShell(appId, false);
            el.shellBg.style.opacity = "0";
            el.shellFg.style.opacity = "0";
            const dur = openDuration();
            const ok = await run(dur, (p) => {
                const e = TD.morph.smoothRamp(p);
                const l = TD.morph.lerp(cardR.left, 0, e);
                const t = TD.morph.lerp(cardR.top, 0, e);
                const w = TD.morph.lerp(cardR.width, W, e);
                const h = TD.morph.lerp(cardR.height, H, e);
                const r = TD.morph.lerp(20, SCREEN_RADIUS, e);
                applyFrame(Object.assign({}, TD.morph.computeOpen(p, cardR, fullBounds, SCREEN_RADIUS, false, 0.86), {
                    shellLeft: l, shellTop: t, shellWidth: w, shellHeight: h, shellCornerRadiusPx: r,
                    innerWidth: w, innerHeight: h, liveAlpha: TD.morph.smoothRamp(p * 1.6),
                }));
            });
            if (ok) scene.showSettledApp(appId);
        }

        async function closeToHome(opts = {}) {
            if (scene.state.mode === "recents") {
                scene.showHome();
                scene.toast("返回桌面");
                return;
            }
            if (scene.state.mode !== "app") return;
            const appId = scene.state.currentApp;
            const style = store.get("app_transition_style");
            const anchorMode = store.get("demo_icon_anchor_mode");
            const realAnchor = anchorMode === "launcher_icon" ? scene.iconRect(appId) : null;
            const icon = realAnchor || TD.morph.fallbackIconAnchor(fullBounds);
            const dissolveAtEnd = !realAnchor && style === "default";

            if (style !== "default" || !store.get("app_transition_scale_rotate_enabled")) {
                await playPreset(appId, false, icon);
                if (!opts.silent) scene.toast(`关闭 ${TD.apps.nameOf(appId)} → 桌面`);
                return;
            }

            el.layerAppSettled.style.display = "none";
            el.layerHome.style.display = "block";
            prepareShell(appId, false);
            el.shellSnap.style.display = "none";
            const ok = await run(openDuration(), (p) => {
                const f = TD.morph.computeClose(p, icon, fullBounds, SCREEN_RADIUS, false, dissolveAtEnd);
                applyFrame(f);
                el.layerHome.style.transform = `scale(${TD.morph.lerp(0.92, 1, TD.morph.smoothRamp(p))})`;
            });
            if (!ok) return;
            scene.showHome();
            if (!opts.silent) {
                scene.toast(`关闭 ${TD.apps.nameOf(appId)}（${realAnchor ? "回到真实图标位置" : "兜底位置·末段溶解"}）`);
            }
        }

        // ---- 上滑箭头手势：拖动时 App 窗口保持不动，只升箭头 ----
        function beginArrow() {
            cancelAll();
            // 不改动窗口位置，仅重置 home transform
            el.layerHome.style.transform = "";
            el.arrowChip.style.opacity = "0";
            el.arrowHint.style.opacity = "0";
            updateArrowDrag(0, arrowMaxDrag());
        }

        function arrowMaxDrag() {
            const pct = Number(store.get("recents_arrow_trigger_height_percent")) || 20;
            return H * (pct / 100);
        }

        function updateArrowDrag(dragPx, maxDragPx) {
            const p = TD.morph.clamp01(dragPx / maxDragPx);
            const size = 64 + p * 10;
            const x = W / 2 - size / 2;
            const y = (H - 92) - dragPx * 0.78;
            el.arrowChip.style.width = size + "px";
            el.arrowChip.style.height = size + "px";
            el.arrowChip.style.transform = `translate3d(${x}px, ${y}px, 0) scale(${1 + 0.08 * Math.sin(p * Math.PI)})`;
            el.arrowChip.style.opacity = String(TD.morph.clamp01(dragPx / 18));
            const reached = p >= 1;
            el.arrowChip.style.borderColor = reached ? "#4ade80" : "rgba(92,200,255,.9)";
            el.arrowChip.style.boxShadow = reached ? "0 0 30px rgba(74,222,128,.55)" : "0 0 24px rgba(92,200,255,.45)";
            el.arrowHint.style.left = "50%";
            el.arrowHint.style.top = Math.max(120, y - 38) + "px";
            el.arrowHint.textContent = reached ? "松手进入网格最近任务" : `上滑中 ${Math.round(p * 100)}% · 松开取消`;
            el.arrowHint.style.opacity = String(TD.morph.clamp01((dragPx - 8) / 20));
        }

        async function cancelArrow() {
            const startTf = el.arrowChip.style.transform;
            const m = /translate3d\(([-\d.]+)px,\s*([-\d.]+)px/.exec(startTf);
            const sx = m ? Number(m[1]) : W / 2 - 32, sy = m ? Number(m[2]) : H - 92;
            const tx = W / 2 - 32, ty = H - 74;
            await run(200, (p) => {
                const e = TD.morph.easeOutCubic(p);
                el.arrowChip.style.transform = `translate3d(${TD.morph.lerp(sx, tx, e)}px, ${TD.morph.lerp(sy, ty, e)}px, 0) scale(1)`;
                el.arrowChip.style.opacity = String(1 - e);
                el.arrowHint.style.opacity = "0";
            });
            el.arrowChip.style.opacity = "0";
        }

        async function commitArrowToRecents() {
            const my = token;
            if (scene.state.mode !== "app") {
                el.arrowChip.style.opacity = "0";
                el.arrowHint.style.opacity = "0";
                scene.showRecents();
                scene.toast("进入网格最近任务");
                return;
            }
            const appId = scene.state.currentApp;
            scene.addTaskToFront(appId);
            // 先把网格层渲染在外壳下方，隐藏目标卡片，由外壳来“占位缩进”
            scene.showRecents();
            const card = el.layerRecents.querySelector(`.recents-card[data-task-id="${appId}"]`);
            const preview = card && card.querySelector(".rc-preview");
            const iconEl = card && card.querySelector(".rc-head .adaptive-icon");
            if (!preview) { scene.showRecents(); return; }
            card.style.visibility = "hidden";
            el.layerRecents.style.background = "rgba(10, 15, 24, .82)";
            el.layerRecents.style.backdropFilter = "none";
            const cardR = scene.localRect(preview);
            const iconR = iconEl ? scene.localRect(iconEl) : null;

            // 重新挂载全屏外壳（不缩放外框，由内层平滑缩放贴合卡片）
            el.layerAppSettled.style.display = "none";
            prepareShell(appId, false);
            el.shellBg.style.opacity = "0";
            el.shellFg.style.opacity = "0";

            const chipStartM = /translate3d\(([-\d.]+)px,\s*([-\d.]+)px/.exec(el.arrowChip.style.transform);
            const chipSX = chipStartM ? Number(chipStartM[1]) + 32 : W / 2;
            const chipSY = chipStartM ? Number(chipStartM[2]) + 32 : H - 150;
            el.arrowHint.style.opacity = "0";

            const dur = Math.max(280, openDuration());
            const doShapeMorph = store.get("recents_shape_morph_to_card");
            const myRun = token + 1;

            const finished = await run(dur, (raw) => {
                const p = TD.morph.easeInOutCubic(raw);
                const l = TD.morph.lerp(0, cardR.left, p);
                const t = TD.morph.lerp(0, cardR.top, p);
                const w = TD.morph.lerp(W, cardR.width, p);
                const h = TD.morph.lerp(H, cardR.height, p);
                const r = TD.morph.lerp(SCREEN_RADIUS, 6, p);
                // 内层比外框略慢追平：外框轮廓先收敛，内部内容等比跟着缩
                const innerP = TD.morph.easeInOutCubic(TD.morph.clamp01((raw - 0.07) / 0.93));
                const iw = TD.morph.lerp(W, cardR.width, doShapeMorph ? innerP : p);
                const ih = TD.morph.lerp(H, cardR.height, doShapeMorph ? innerP : p);
                const innerCx = TD.morph.lerp(W / 2, cardR.centerX, innerP);
                const innerCy = TD.morph.lerp(H / 2, cardR.centerY, innerP);

                applyFrame({
                    shellLeft: l, shellTop: t, shellWidth: w, shellHeight: h, shellCornerRadiusPx: r,
                    innerLeft: innerCx - iw / 2, innerTop: innerCy - ih / 2, innerWidth: iw, innerHeight: ih,
                    liveAlpha: 1, snapshotAlpha: 0, iconBgAlpha: 0,
                    fgCenterX: l + w / 2, fgCenterY: t + h / 2, fgSidePx: 0, fgAlpha: 0,
                });

                // 箭头飞向卡片左上角的应用图标位置
                if (iconR) {
                    const ix = TD.morph.lerp(chipSX - 32, iconR.left, p);
                    const iy = TD.morph.lerp(chipSY - 32, iconR.top, p);
                    const s = TD.morph.lerp(1, iconR.width / 64, p);
                    el.arrowChip.style.transform = `translate3d(${ix}px, ${iy}px, 0) scale(${s})`;
                    el.arrowChip.style.opacity = String(raw < 0.9 ? 1 : 1 - (raw - 0.9) / 0.1);
                } else {
                    el.arrowChip.style.opacity = String(1 - p);
                }
            });

            if (!finished || !isCurrent(myRun)) {
                card.style.visibility = "visible";
                el.layerRecents.style.background = "";
                el.layerRecents.style.backdropFilter = "";
                el.shellOverlay.style.display = "none";
                return;
            }
            el.arrowChip.style.opacity = "0";
            card.style.visibility = "visible";
            el.layerRecents.style.background = "";
            el.layerRecents.style.backdropFilter = "";
            el.shellOverlay.style.display = "none";
            scene.toast("上滑确认：窗口缩进网格最近任务");
        }

        async function simulateArrowSwipe() {
            beginArrow();
            const maxDrag = arrowMaxDrag();
            await run(420, (p) => updateArrowDrag(maxDrag * TD.morph.easeInOutCubic(p) * 1.02, maxDrag));
            await commitArrowToRecents();
        }

        // ---- 边缘长滑 HUD ----
        let lastEdgeState = { pct: 0, reached: false, side: "left" };
        function updateEdgeHud(side, swipePx) {
            const pct = (swipePx / W) * 100;
            const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
            const reached = pct >= threshold;
            const action = store.get("long_swipe_back_action");
            lastEdgeState = { pct, reached, side };

            el.edgeHud.classList.toggle("show", true);
            el.edgeHud.classList.toggle("reached", reached);
            el.edgeHud.classList.toggle("bg-mode", action === "background");
            el.edgeHud.querySelector(".edge-hud-pct").textContent = Math.round(pct) + "%";
            el.edgeHud.querySelector(".edge-fill").style.width = Math.min(100, pct) + "%";
            el.edgeHud.querySelector(".edge-threshold-tick").style.left = threshold + "%";
            const actionLabel = action === "kill" ? "关闭应用（杀进程）" : "退到后台";
            el.edgeHud.querySelector(".edge-hud-action").textContent = reached
                ? `松手执行：${actionLabel}（≥${threshold}%）`
                : `未达 ${threshold}%：松手 = 普通返回`;
            return lastEdgeState;
        }

        function hideEdgeHud() {
            el.edgeHud.classList.remove("show");
        }

        async function executeEdgeRelease(reached, pctText) {
            const appId = scene.state.mode === "app" ? scene.state.currentApp : scene.state.tasks[0];
            const threshold = store.get("long_swipe_back_threshold_percent");
            if (!reached) {
                if (scene.state.mode === "recents") scene.showHome();
                else if (scene.state.mode === "app" && scene.state.currentApp === "settings") {
                    // Settings 普通返回：保持在应用内，展示返回提示
                }
                scene.toast(`普通返回 Back（峰值 ${Math.round(pctText)}%，未达 ${threshold}%）`);
                return;
            }
            const action = store.get("long_swipe_back_action");
            if (!appId) { scene.toast("没有可处理的前台任务"); return; }
            if (action === "kill") {
                // 杀 App：从最近任务移除 + 窗口快速收束消失
                scene.removeTask(appId);
                if (scene.state.mode === "app" && scene.state.currentApp === appId) {
                    el.layerAppSettled.style.display = "none";
                    prepareShell(appId, false);
                    el.shellBg.style.opacity = "0";
                    el.shellFg.style.opacity = "0";
                    await run(240, (p) => {
                        const s = TD.morph.lerp(1, 0.84, TD.morph.easeOutCubic(p));
                        el.shellOuter.style.width = W + "px";
                        el.shellOuter.style.height = H + "px";
                        el.shellOuter.style.transform = `translate3d(${(W - W * s) / 2}px, ${(H - H * s) / 2}px, 0) scale(${s})`;
                        el.shellOuter.style.clipPath = "none";
                        el.shellOverlay.style.opacity = String(1 - p);
                    });
                    el.shellOverlay.style.display = "none";
                    scene.showHome();
                } else if (scene.state.mode === "recents") {
                    scene.renderRecents();
                }
                scene.toast(`已结束 ${TD.apps.nameOf(appId)}（已从最近任务移除）`);
            } else {
                scene.toast(`已退到后台：${TD.apps.nameOf(appId)}（卡片保留在最近任务）`);
                await closeToHome({ silent: true });
                scene.toast(`已退到后台：${TD.apps.nameOf(appId)}`);
            }
        }

        async function simulateLongSwipe(mode) {
            const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
            const targetPct = mode === "pass" ? threshold + 8 : threshold * 0.55;
            const side = mode === "right" ? "right" : "left";
            let last = { pct: 0, reached: false };
            await run(520, (p) => {
                last = updateEdgeHud(side, (W * targetPct / 100) * TD.morph.easeInOutCubic(p));
            });
            hideEdgeHud();
            await executeEdgeRelease(last.reached, last.pct);
        }

        return {
            openFromIcon, openFromCard, closeToHome, cancelAll,
            beginArrow, updateArrowDrag, cancelArrow, commitArrowToRecents, simulateArrowSwipe, arrowMaxDrag,
            updateEdgeHud, hideEdgeHud, executeEdgeRelease, simulateLongSwipe,
            setSlowFactor: (f) => { slowFactor = f; },
            getSlowFactor: () => slowFactor,
        };
    };
})();
