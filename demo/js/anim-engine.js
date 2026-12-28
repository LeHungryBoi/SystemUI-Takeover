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

        function resetInkGroup(group) {
            group.removeAttribute("transform");
            group.style.opacity = "0";
        }

        // 立即取消正在播放的时间线（不推进最后一帧）
        function cancelAll() {
            token++;
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            resetInkGroup(el.inkBottom);
            resetInkGroup(el.inkSide);
            el.inkBottom.classList.remove("recents");
            el.inkSide.classList.remove("reached", "bg-mode");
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

        async function openFromIcon(appId, iconRectOverride) {
            const icon = iconRectOverride || scene.iconRect(appId) || TD.morph.fallbackIconAnchor(fullBounds);
            if (!store.get("app_transition_scale_rotate_enabled")) {
                scene.showSettledApp(appId);
                scene.toast("过渡开关已关闭：直接打开 " + TD.apps.nameOf(appId));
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
            if (!store.get("app_transition_scale_rotate_enabled")) {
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
            const anchorMode = store.get("demo_icon_anchor_mode");
            const realAnchor = anchorMode === "launcher_icon" ? scene.iconRect(appId) : null;
            const icon = realAnchor || TD.morph.fallbackIconAnchor(fullBounds);
            const dissolveAtEnd = !realAnchor;

            if (!store.get("app_transition_scale_rotate_enabled")) {
                scene.showHome();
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

        // ---- 纯矢量手势墨迹：底部箭头绘制 → 回桌面屋顶 → 叠层箭头（最近任务） ----
        const bottomInk = { tipX: W / 2, tipY: H - 120 };

        function drawPath(node, d, progress) {
            node.setAttribute("d", d);
            node.style.strokeDasharray = "1";
            node.style.strokeDashoffset = String(1 - TD.morph.clamp01(progress));
        }

        function resetBottomInk() {
            el.inkBottom.removeAttribute("transform");
            el.inkBottom.style.opacity = "0";
            el.inkBottom.classList.remove("recents");
        }

        function beginArrow() {
            cancelAll();
            el.layerHome.style.transform = "";
            el.inkBottom.style.opacity = "1";
            updateArrowDrag(0, arrowMaxDrag());
        }

        function arrowMaxDrag() {
            const pct = Number(store.get("recents_arrow_trigger_height_percent")) || 20;
            return H * (pct / 100);
        }

        function updateArrowDrag(dragPx, maxDragPx) {
            const maxDrag = maxDragPx || arrowMaxDrag();
            const p = TD.morph.clamp01(dragPx / maxDrag);
            const reached = dragPx >= maxDrag;
            const baseY = H - 28;
            const tipY = baseY - Math.min(190, 18 + dragPx * 0.86);
            bottomInk.tipX = W / 2;
            bottomInk.tipY = tipY;

            el.inkBottom.style.opacity = "1";
            el.inkBottom.classList.toggle("recents", reached);
            const stemD = `M ${W / 2} ${baseY} C ${W / 2} ${baseY - 36}, ${W / 2} ${tipY + 46}, ${W / 2} ${tipY}`;
            drawPath(el.inkBottomStem, stemD, dragPx / 26);
            drawPath(el.inkBottomGlow, stemD, dragPx / 26);

            // 第一段是展开的“回家屋顶/箭翼”；逼近第二段时收紧成锐箭头，过阈值再长出两层叠翼
            const tighten = TD.morph.clamp01((p - 0.45) / 0.55);
            const wing = 23 - tighten * 4 + Math.sin(p * Math.PI) * 3;
            const wingDrop = 21 - tighten * 7;
            const headD = `M ${W / 2 - wing} ${tipY + wingDrop} Q ${W / 2 - wing * 0.42} ${tipY + wingDrop * 0.25} ${W / 2} ${tipY} Q ${W / 2 + wing * 0.42} ${tipY + wingDrop * 0.25} ${W / 2 + wing} ${tipY + wingDrop}`;
            el.inkBottomHead.setAttribute("d", headD);
            el.inkBottomHead.style.opacity = String(TD.morph.clamp01((dragPx - 6) / 16));

            const chevD = (cy, half) => `M ${W / 2 - half} ${cy + 10} Q ${W / 2 - half * 0.4} ${cy + 2} ${W / 2} ${cy - 5} Q ${W / 2 + half * 0.4} ${cy + 2} ${W / 2 + half} ${cy + 10}`;
            el.inkBottomChev1.setAttribute("d", chevD(tipY - 34, 24));
            el.inkBottomChev2.setAttribute("d", chevD(tipY - 66, 19));
            return reached;
        }

        async function cancelArrow() {
            if (el.inkBottom.style.opacity === "0") return;
            await run(160, (p) => {
                const e = TD.morph.easeOutCubic(p);
                el.inkBottom.setAttribute("transform", `translate(0 ${e * 28})`);
                el.inkBottom.style.opacity = String(1 - e);
            });
            resetBottomInk();
        }

        // 第一段松手：箭头下沉收回手势条，随后执行 Default 回桌面过渡
        async function commitInkToHome() {
            await run(175, (p) => {
                const e = TD.morph.easeInOutCubic(p);
                el.inkBottom.setAttribute("transform", `translate(0 ${e * 42})`);
                el.inkBottom.style.opacity = String(1 - e);
            });
            resetBottomInk();
            if (scene.state.mode === "app") await closeToHome();
            else if (scene.state.mode === "recents") { scene.showHome(); scene.toast("返回桌面"); }
            else scene.toast("已在桌面（第一段上滑）");
        }

        async function commitArrowToRecents() {
            const chipSX = bottomInk.tipX;
            const chipSY = bottomInk.tipY;
            if (scene.state.mode !== "app") {
                await run(150, (p) => { el.inkBottom.style.opacity = String(1 - p); });
                resetBottomInk();
                scene.showRecents();
                scene.toast("第二段上滑：进入网格最近任务");
                return;
            }
            const appId = scene.state.currentApp;
            scene.addTaskToFront(appId);
            scene.showRecents();
            const card = el.layerRecents.querySelector(`.recents-card[data-task-id="${appId}"]`);
            const preview = card && card.querySelector(".rc-preview");
            const iconEl = card && card.querySelector(".rc-head .adaptive-icon");
            if (!preview) { resetBottomInk(); scene.showRecents(); return; }
            card.style.visibility = "hidden";
            el.layerRecents.style.background = "rgba(10, 15, 24, .82)";
            el.layerRecents.style.backdropFilter = "none";
            const cardR = scene.localRect(preview);
            const iconR = iconEl ? scene.localRect(iconEl) : null;

            el.layerAppSettled.style.display = "none";
            prepareShell(appId, false);
            el.shellBg.style.opacity = "0";
            el.shellFg.style.opacity = "0";

            const dur = Math.max(280, openDuration());
            const doShapeMorph = store.get("recents_shape_morph_to_card");
            const myRun = token + 1;
            const targetX = iconR ? iconR.left + iconR.width / 2 : cardR.centerX;
            const targetY = iconR ? iconR.top + iconR.height / 2 : cardR.top;

            const finished = await run(dur, (raw) => {
                const p = TD.morph.easeInOutCubic(raw);
                const l = TD.morph.lerp(0, cardR.left, p);
                const t = TD.morph.lerp(0, cardR.top, p);
                const w = TD.morph.lerp(W, cardR.width, p);
                const h = TD.morph.lerp(H, cardR.height, p);
                const r = TD.morph.lerp(SCREEN_RADIUS, 6, p);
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

                // 整组叠层箭头收拢成一束飞向卡片图标
                const ix = TD.morph.lerp(chipSX, targetX, p);
                const iy = TD.morph.lerp(chipSY, targetY, p);
                const s = TD.morph.lerp(1, 0.32, p);
                el.inkBottom.setAttribute("transform", `translate(${ix} ${iy}) scale(${s}) translate(${-chipSX} ${-chipSY})`);
                const showInk = store.get("recents_arrow_feedback_enabled");
                el.inkBottom.style.opacity = showInk ? String(raw < 0.72 ? 1 : Math.max(0, 1 - (raw - 0.72) / 0.28)) : "0";
            });

            if (!finished || !isCurrent(myRun)) {
                card.style.visibility = "visible";
                el.layerRecents.style.background = "";
                el.layerRecents.style.backdropFilter = "";
                el.shellOverlay.style.display = "none";
                resetBottomInk();
                return;
            }
            resetBottomInk();
            card.style.visibility = "visible";
            el.layerRecents.style.background = "";
            el.layerRecents.style.backdropFilter = "";
            el.shellOverlay.style.display = "none";
            scene.toast("第二段上滑确认：窗口缩进网格最近任务");
        }

        async function simulateArrowSwipe() {
            beginArrow();
            const maxDrag = arrowMaxDrag();
            await run(420, (p) => updateArrowDrag(maxDrag * TD.morph.easeInOutCubic(p) * 1.04, maxDrag));
            await commitArrowToRecents();
        }

        // ---- 边缘手势墨迹：未达阈值是朝边缘回勾的 Back 箭头；过阈值分叉成 X 爆裂（杀应用）或双层下沉箭头（退后台） ----
        let lastEdgeState = { pct: 0, reached: false, side: "left" };
        function updateEdgeHud(side, swipePx, anchorY) {
            const pct = (swipePx / W) * 100;
            const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
            const reached = pct >= threshold;
            const action = store.get("long_swipe_back_action");
            lastEdgeState = { pct, reached, side };

            const killReached = reached && action !== "background";
            el.inkSide.style.opacity = "1";
            el.inkSide.classList.toggle("reached", killReached);
            el.inkSide.classList.toggle("bg-mode", reached && action === "background");

            const dir = side === "left" ? 1 : -1;
            const ox = side === "left" ? 2 : W - 2;
            const y = anchorY || H * 0.46;
            const ex = ox + dir * Math.min(225, swipePx * 0.82);
            const stemD = `M ${ox} ${y} C ${ox + dir * 30} ${y - 12}, ${ex - dir * 42} ${y + 10}, ${ex} ${y}`;
            drawPath(el.inkSideStem, stemD, swipePx / 22);
            drawPath(el.inkSideGlow, stemD, swipePx / 22);

            el.inkSideHead.style.opacity = "1";
            el.inkSideExtra.style.opacity = "0";
            if (!reached) {
                // 回勾箭头：尖端指回屏幕边缘
                const tipX = ex - dir * 18;
                const wingX = ex + dir * 3;
                el.inkSideHead.setAttribute("d", `M ${wingX} ${y - 16} L ${tipX} ${y} L ${wingX} ${y + 16}`);
                el.inkSideHead.style.strokeDasharray = "none";
            } else if (killReached) {
                // 杀应用：箭头头部裂成 X，外圈火花随超出阈值的距离继续绽放
                const cx = ex - dir * 4, r = 16;
                el.inkSideHead.setAttribute("d", `M ${cx - r} ${y - r} L ${cx + r} ${y + r} M ${cx - r} ${y + r} L ${cx + r} ${y - r}`);
                el.inkSideHead.style.strokeDasharray = "none";
                el.inkSideStem.style.opacity = "0.42";
                const bloom = TD.morph.clamp01((pct - threshold) / 14);
                const inner = 22 + bloom * 4, outer = 30 + bloom * 16;
                el.sideSparks.forEach((line, i) => {
                    const a = (Math.PI * 2 * i) / el.sideSparks.length + Math.PI / 8;
                    line.setAttribute("d", `M ${cx + Math.cos(a) * inner} ${y + Math.sin(a) * inner} L ${cx + Math.cos(a) * outer} ${y + Math.sin(a) * outer}`);
                    line.style.opacity = String(reached ? 0.65 + bloom * 0.35 : 0);
                    line.style.strokeDasharray = "none";
                });
            } else {
                // 退后台：双层下沉/收纳箭头
                el.inkSideExtra.style.opacity = "1";
                el.inkSideHead.setAttribute("d", `M ${ex - dir * 18} ${y - 14} L ${ex} ${y + 8} L ${ex + dir * 18} ${y - 14}`);
                el.inkSideExtra.setAttribute("d", `M ${ex - dir * 12} ${y - 26} L ${ex + dir * 4} ${y - 10} L ${ex + dir * 20} ${y - 26}`);
                el.inkSideHead.style.strokeDasharray = "none";
                el.inkSideExtra.style.strokeDasharray = "none";
            }
            if (!killReached) el.sideSparks.forEach((line) => { line.style.opacity = "0"; });
            el.inkSideStem.style.opacity = reached && killReached ? "0.42" : "1";
            return lastEdgeState;
        }

        async function hideEdgeHud(animate = true) {
            if (!animate || el.inkSide.style.opacity === "0") {
                resetInkGroup(el.inkSide);
                return;
            }
            await run(140, (p) => { el.inkSide.style.opacity = String(1 - TD.morph.easeOutCubic(p)); });
            resetInkGroup(el.inkSide);
        }

        async function executeEdgeRelease(reached, pctText) {
            await hideEdgeHud(true);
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
            await executeEdgeRelease(last.reached, last.pct);
        }

        return {
            openFromIcon, openFromCard, closeToHome, cancelAll,
            beginArrow, updateArrowDrag, cancelArrow, commitArrowToRecents, commitInkToHome, simulateArrowSwipe, arrowMaxDrag,
            updateEdgeHud, hideEdgeHud, executeEdgeRelease, simulateLongSwipe,
            setSlowFactor: (f) => { slowFactor = f; },
            getSlowFactor: () => slowFactor,
        };
    };
})();
