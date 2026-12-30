// 动画编排引擎：所有过渡统一走 timelines.js 的 prepare/frame/commit 时间线，
// 实时播放与命令式 seek/逐帧步进共用同一 frame(p)，保证随时跳到任意进度都是用户真实会看到的那一帧。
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

        function runWithToken(my, durationMs, onFrame) {
            const scaledDuration = Math.max(30, durationMs * slowFactor);
            onFrame(0);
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

        const ink = TD.createInkFeedback(scene, store, runWithToken);
        const openDuration = () => Number(store.get("app_transition_duration_ms")) || 380;

        function prepareShell(appId, withSnapshot) {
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
            el.shellOverlay.style.opacity = "1";
            el.shellOuter.style.opacity = "1";
        }

        function applyFrame(f) {
            el.shellOuter.style.left = "0px";
            el.shellOuter.style.top = "0px";
            el.shellOuter.style.width = f.shellWidth + "px";
            el.shellOuter.style.height = f.shellHeight + "px";
            el.shellOuter.style.transform = `translate3d(${f.shellLeft}px, ${f.shellTop}px, 0)`;
            const tr = f.shellTopRadiusPx !== undefined ? f.shellTopRadiusPx : f.shellCornerRadiusPx;
            const br = f.shellBottomRadiusPx !== undefined ? f.shellBottomRadiusPx : f.shellCornerRadiusPx;
            const rad = `${tr}px ${tr}px ${br}px ${br}px`;
            el.shellOuter.style.borderRadius = rad;
            el.shellOuter.style.clipPath = `inset(0px round ${rad})`;

            const sx = f.innerWidth / W;
            const lx = f.innerLeft - f.shellLeft;
            const ly = f.innerTop - f.shellTop;
            const innerTf = `translate3d(${lx}px, ${ly}px, 0) scale(${sx})`;

            el.shellLive.style.width = W + "px";
            el.shellLive.style.height = H + "px";
            el.shellLive.style.transform = innerTf;
            el.shellLive.style.opacity = f.liveAlpha;

            el.shellSnap.style.width = W + "px";
            el.shellSnap.style.height = H + "px";
            el.shellSnap.style.transform = innerTf;
            el.shellSnap.style.opacity = el.shellSnap.style.display === "none" ? "0" : f.snapshotAlpha;

            el.shellBg.style.opacity = f.iconBgAlpha;

            el.shellFg.style.width = f.fgSidePx + "px";
            el.shellFg.style.height = f.fgSidePx + "px";
            el.shellFg.style.transform = `translate3d(${f.fgCenterX - f.shellLeft - f.fgSidePx / 2}px, ${f.fgCenterY - f.shellTop - f.fgSidePx / 2}px, 0)`;
            el.shellFg.style.opacity = f.fgAlpha;
        }

        function setCardP(card, e) {
            card._enterP = e;
            card.style.opacity = String(e);
            card.style.transform = e >= 0.999 ? "none" : `translate3d(0px, ${((1 - e) * 26).toFixed(2)}px, 0) scale(${(0.94 + 0.06 * e).toFixed(4)})`;
        }

        const builders = TD.buildTimelines({
            scene, store, ink, fullBounds, applyFrame, prepareShell, setCardP, openDuration,
        });

        // ---- 场景预设注册表（供命令接口与进度条下拉框直接使用） ----
        const SCENARIO_DEFS = [
            { id: "open_icon", group: "App ↔ Home", label: "开 App（图标壳 → 快照 → App）", build: () => builders.openIcon({ appId: "settings", resetStage: true, page: 1 }) },
            { id: "close_home", group: "App ↔ Home", label: "关 App → 精确回当前页图标", build: () => builders.closeHome({ appId: "settings", resetStage: true, page: 1 }) },
            { id: "close_offscreen_dissolve", group: "App ↔ Home", label: "离屏图标 → 当前页收拢溶解", build: () => builders.closeHome({ appId: "maps", resetStage: true, page: 1, forceMode: "dissolve" }) },
            { id: "close_offscreen_switch", group: "App ↔ Home", label: "离屏图标 → 滑到图标页收拢", build: () => builders.closeHome({ appId: "maps", resetStage: true, page: 1, forceMode: "switch_page" }) },
            { id: "back_prev_app", group: "App ↔ Home", label: "App 内普通 Back → 上一应用", build: () => builders.backPrev({ fromApp: "settings", toApp: "spotify", resetStage: true }) },
            { id: "home_to_recents", group: "最近任务四方向", label: "Launcher → Recent", build: () => builders.homeToRecents({ resetStage: true }) },
            { id: "recents_to_home", group: "最近任务四方向", label: "Recent → Launcher", build: () => builders.recentsToHome({ resetStage: true }) },
            { id: "app_to_recents", group: "最近任务四方向", label: "App → Recent（窗口缩进卡片）", build: () => builders.appToRecents({ appId: "spotify", resetStage: true }) },
            { id: "recents_to_app", group: "最近任务四方向", label: "Recent → App（点卡片原地展开）", build: () => builders.cardToApp({ appId: "maps", resetStage: true }) },
            { id: "ink_side_back_left", group: "手势墨迹", label: "左边缘短滑 Back 箭头（内指 →）", build: () => builders.inkSideBack({ side: "left" }) },
            { id: "ink_side_back_right", group: "手势墨迹", label: "右边缘短滑 Back 箭头（内指 ←）", build: () => builders.inkSideBack({ side: "right" }) },
            { id: "ink_side_long_left", group: "手势墨迹", label: "左边缘长滑达标 → X 火花", build: () => builders.inkSideLongKill({ side: "left" }) },
            { id: "ink_side_long_right", group: "手势墨迹", label: "右边缘长滑达标 → X 火花", build: () => builders.inkSideLongKill({ side: "right" }) },
            { id: "ink_bottom_home", group: "手势墨迹", label: "组合：底部短上滑收墨 → 关回桌面", build: () => builders.inkBottomHome() },
            { id: "ink_arrow_recents", group: "手势墨迹", label: "组合：二段绿箭生长 → 缩进最近任务", build: () => builders.inkArrowRecents() },
        ];

        let activeScenario = null; // { id, tl, p, committed }
        const progressSubs = new Set();
        const notifyProgress = () => progressSubs.forEach((fn) => fn(getScenarioState()));

        function getScenarioState() {
            return {
                id: activeScenario ? activeScenario.id : null,
                p: activeScenario ? activeScenario.p : 0,
                committed: activeScenario ? activeScenario.committed : false,
                playing: activeScenario ? !activeScenario.committed && playingScenarioToken === token : false,
            };
        }
        let playingScenarioToken = -1;

        // 播放已 prepare 的时间线（从 startP 播到 1 并 commit）
        function playTimeline(tl, my, startP = 0, onP = null) {
            const s0 = TD.morph.clamp01(startP);
            const dur = Math.max(30, (tl.durationMs || openDuration()) * (1 - s0));
            return runWithToken(my, dur, (q) => {
                const p = s0 + (1 - s0) * q;
                tl.frame(p);
                if (onP) onP(p);
            }).then((ok) => {
                if (!ok || !isCurrent(my)) return false;
                tl.commit();
                if (onP) onP(1);
                return true;
            });
        }

        function runBuiltTimeline(tl, my, startP = 0) {
            tl.prepare();
            return playTimeline(tl, my, startP);
        }

        function stabilizeBeforeRoute() {
            activeScenario = null;
            playingScenarioToken = -1;
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            scene.restoreAllAnchors();
            if (scene.state.mode === "app") {
                el.layerHome.style.display = "none";
                if (scene.state.currentApp) el.layerAppSettled.innerHTML = TD.apps.renderScreen(scene.state.currentApp);
                el.layerAppSettled.style.display = "block";
                el.layerRecents.style.display = "none";
                scene.resetRecentsStyles();
            } else if (scene.state.mode === "recents") {
                el.layerRecents.style.display = "block";
                el.layerRecents.querySelectorAll(".rc-preview").forEach((pv) => { pv.style.visibility = ""; });
            }
        }

        function cancelAll() {
            nextToken();
            activeScenario = null;
            playingScenarioToken = -1;
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            ink.resetBottom();
            ink.resetSide();
            scene.restoreAllAnchors();
            if (scene.state.mode === "home") scene.setHomeScale(1);
        }

        // ---- 命令式逐帧 / 播放接口（供页面进度条与 window.TD.demoCtl 调用） ----
        function seekScenario(id, p) {
            const def = SCENARIO_DEFS.find((d) => d.id === id);
            if (!def) return false;
            const f = TD.morph.clamp01(Number(p) || 0);
            nextToken();
            playingScenarioToken = -1;
            if (!activeScenario || activeScenario.id !== id || activeScenario.committed) {
                const tl = def.build();
                tl.prepare();
                activeScenario = { id, tl, p: f, committed: false };
            } else {
                activeScenario.p = f;
            }
            activeScenario.tl.frame(f);
            notifyProgress();
            return true;
        }

        async function playScenario(id, fromP = null) {
            const def = SCENARIO_DEFS.find((d) => d.id === id);
            if (!def) return false;
            if (!activeScenario || activeScenario.id !== id || activeScenario.committed || fromP !== null) {
                nextToken();
                const tl = def.build();
                tl.prepare();
                const p0 = fromP !== null ? TD.morph.clamp01(Number(fromP) || 0) : 0;
                activeScenario = { id, tl, p: p0, committed: false };
            }
            const my = nextToken();
            playingScenarioToken = my;
            const tl = activeScenario.tl;
            const p0 = activeScenario.p;
            notifyProgress();
            const ok = await runWithToken(my, Math.max(30, tl.durationMs * (1 - p0)), (q) => {
                const p = p0 + (1 - p0) * q;
                activeScenario.p = p;
                tl.frame(p);
                notifyProgress();
            });
            if (!ok || !isCurrent(my)) {
                if (playingScenarioToken === my) playingScenarioToken = -1;
                notifyProgress();
                return false;
            }
            tl.commit();
            if (activeScenario) { activeScenario.committed = true; activeScenario.p = 1; }
            if (playingScenarioToken === my) playingScenarioToken = -1;
            notifyProgress();
            return true;
        }

        function pauseScenario() {
            if (playingScenarioToken === token) {
                nextToken();
                playingScenarioToken = -1;
                notifyProgress();
            }
        }

        async function toggleScenarioPlay() {
            const s = getScenarioState();
            if (s.playing) { pauseScenario(); return; }
            const from = s.id && !s.committed ? s.p : 0;
            await playScenario(s.id || "open_icon", from >= 0.999 ? 0 : from);
        }

        function stepScenario(deltaP) {
            const id = (activeScenario && activeScenario.id) || "open_icon";
            const base = activeScenario && !activeScenario.committed ? activeScenario.p : 0;
            seekScenario(id, base + deltaP);
        }

        // ---- 桌面多页滑动与吸附 ----
        function snapHomePage(targetPage) {
            const my = nextToken();
            stabilizeBeforeRoute();
            const toPage = Math.max(0, Math.min(scene.homePageCount - 1, targetPage));
            const fromX = scene.getTrackX();
            const toX = -toPage * W;
            scene.state.pageSettled = false;
            runWithToken(my, 320, (p) => {
                scene.setTrackX(TD.morph.lerp(fromX, toX, TD.morph.easeOutCubic(p)));
            }).then((ok) => {
                if (!ok || !isCurrent(my)) return;
                scene.setHomePageImmediate(toPage);
            });
        }

        function beginHomePageDrag() { nextToken(); stabilizeBeforeRoute(); scene.state.pageSettled = false; }

        function updateHomePageDrag(dx) {
            const baseX = -scene.state.homePage * W;
            let rawX = baseX + dx;
            const minX = -(scene.homePageCount - 1) * W;
            if (rawX > 0) rawX *= 0.3;
            else if (rawX < minX) rawX = minX + (rawX - minX) * 0.3;
            scene.setTrackX(rawX);
        }

        function finishHomePageDrag(dx) {
            let target = scene.state.homePage;
            if (dx <= -W * 0.18) target += 1;
            else if (dx >= W * 0.18) target -= 1;
            snapHomePage(target);
        }

        // ---- 公开交互路由（与 scenario 共用 builders） ----
        async function openFromIcon(appId, iconRectOverride) {
            const my = nextToken();
            stabilizeBeforeRoute();
            ink.resetBottom();
            if (!store.get("app_transition_scale_rotate_enabled")) {
                scene.showSettledApp(appId);
                scene.toast("过渡开关已关闭：直接打开 " + TD.apps.nameOf(appId));
                return true;
            }
            const ok = await runBuiltTimeline(builders.openIcon({ appId, iconRectOverride, resetStage: false }), my);
            if (ok) scene.toast("打开 " + TD.apps.nameOf(appId));
            return ok;
        }

        async function closeToHome(opts = {}) {
            if (scene.state.mode === "recents") return closeRecentsToHome(opts);
            if (scene.state.mode !== "app") return false;
            const appId = scene.state.currentApp;
            if (!store.get("app_transition_scale_rotate_enabled")) {
                scene.showHome();
                if (!opts.silent) scene.toast(`关闭 ${TD.apps.nameOf(appId)} → 桌面`);
                return true;
            }
            const my = nextToken();
            stabilizeBeforeRoute();
            const tl = builders.closeHome({ appId, resetStage: false });
            const ok = await runBuiltTimeline(tl, my);
            if (!ok) return false;
            if (!opts.silent) {
                const m = tl.meta;
                if (m.useRealLanding && m.switchPage) scene.toast(`图标在第 ${m.targetPage + 1} 页 → 平滑滑到该页并精确收拢`);
                else if (m.useRealLanding) scene.toast(`关闭 ${TD.apps.nameOf(appId)}（精确回到当前图标位置）`);
                else if (m.canUseReal && !m.infoVisible && m.iconPage != null) scene.toast(`图标不在当前页（在第 ${m.iconPage + 1} 页）→ 当前页收拢溶解，不跳页`);
                else scene.toast(`关闭 ${TD.apps.nameOf(appId)}（兜底位置·末段溶解）`);
            }
            return true;
        }

        async function openFromCard(appId) {
            const my = nextToken();
            stabilizeBeforeRoute();
            if (!store.get("app_transition_scale_rotate_enabled")) { scene.showSettledApp(appId); return true; }
            const ok = await runBuiltTimeline(builders.cardToApp({ appId, resetStage: false }), my);
            if (ok) scene.toast("从卡片原地展开 → " + TD.apps.nameOf(appId));
            return ok;
        }

        async function openRecents(opts = {}) {
            if (scene.state.mode === "recents") return false;
            const my = nextToken();
            stabilizeBeforeRoute();
            let ok = false;
            if (scene.state.mode === "app") {
                ok = await runBuiltTimeline(builders.appToRecents({ appId: scene.state.currentApp, resetStage: false }), my);
                if (ok && !opts.silent) scene.toast("进入最近任务（App → Recent 连续缩进）");
            } else {
                ok = await runBuiltTimeline(builders.homeToRecents({ resetStage: false }), my);
                if (ok && !opts.silent) scene.toast("进入最近任务（桌面退后，卡片推进浮现）");
            }
            return ok;
        }

        async function closeRecentsToHome(opts = {}) {
            if (scene.state.mode !== "recents") return false;
            const my = nextToken();
            stabilizeBeforeRoute();
            const ok = await runBuiltTimeline(builders.recentsToHome({ resetStage: false }), my);
            if (ok && !opts.silent) scene.toast("最近任务 → 桌面（空间反序收回）");
            return ok;
        }

        async function backToPreviousApp() {
            const target = scene.state.backStack.pop() || null;
            if (!target) {
                await closeToHome({ silent: true });
                scene.toast("普通 Back：无更早应用，关回桌面");
                return;
            }
            const fromApp = scene.state.currentApp;
            const my = nextToken();
            stabilizeBeforeRoute();
            const ok = await runBuiltTimeline(builders.backPrev({ fromApp, toApp: target, resetStage: false }), my);
            if (ok) scene.toast(`普通 Back → 返回上一个应用：${TD.apps.nameOf(target)}`);
        }

        // ---- 底部手势与动作分发 ----
        function beginArrow() { nextToken(); stabilizeBeforeRoute(); ink.beginBottom(); }
        function updateArrowDrag(dragPx, maxDragPx) { return ink.updateBottom(dragPx, maxDragPx); }
        async function cancelArrow() { const my = nextToken(); await ink.cancelBottom(my); }

        async function retractInkThen(my, ms, nextFn) {
            const ok = await runWithToken(my, ms, (p) => {
                const e = TD.morph.easeInOutCubic(p);
                el.inkBottom.setAttribute("transform", `translate(0 ${e * 42})`);
                el.inkBottom.style.opacity = String(1 - e);
            });
            if (!ok || !isCurrent(my)) { ink.resetBottom(); return false; }
            ink.resetBottom();
            return nextFn();
        }

        async function commitInkToHome() {
            if (scene.state.mode === "recents") return commitBottomInRecents();
            const wasHome = scene.state.mode === "home";
            const my = nextToken();
            await retractInkThen(my, 175, () => closeToHome());
            if (wasHome && isCurrent(my)) scene.toast("已在桌面（上滑回桌面）");
        }

        async function commitBottomInRecents() {
            if (scene.state.mode !== "recents") return;
            const my = nextToken();
            if (el.inkBottom.style.opacity !== "0" && store.get("recents_arrow_feedback_enabled")) {
                await retractInkThen(my, 150, async () => true);
                if (!isCurrent(my)) return;
            } else {
                ink.resetBottom();
            }
            const done = await closeRecentsToHome({ silent: true });
            if (done) scene.toast("最近任务内上滑（短滑/绿箭长滑）→ 关闭最近任务回桌面");
        }

        async function commitArrowToRecents() {
            if (scene.state.mode === "recents") { await commitBottomInRecents(); return; }
            const my = nextToken();
            stabilizeBeforeRoute();
            const inkStart = { x: ink.bottomTip.x, y: ink.bottomTip.y };
            const showInk = store.get("recents_arrow_feedback_enabled");

            if (scene.state.mode === "app") {
                const appId = scene.state.currentApp;
                const tl = builders.appToRecents({
                    appId, resetStage: false, withArrowInk: showInk, drawInk: showInk, inkStart,
                });
                tl.prepare();
                const ok = await playTimeline(tl, my);
                ink.resetBottom();
                if (ok) scene.toast("上滑进入最近任务：App 窗口连续缩进最近任务卡片");
            } else {
                tlPrepareInkFade(inkStart, showInk, my);
                const ok = await runBuiltTimeline(builders.homeToRecents({ resetStage: false }), my);
                ink.resetBottom();
                if (ok) scene.toast("上滑进入最近任务：桌面退后进最近任务");
            }
        }

        function tlPrepareInkFade(inkStart, showInk, my) {
            runWithToken(my, Math.max(80, openDuration() * 0.45), (p) => {
                const e = TD.morph.easeInOutCubic(p);
                el.inkBottom.setAttribute("transform", `translate(0 ${-e * 40}) scale(${1 - e * 0.5})`);
                el.inkBottom.style.opacity = showInk ? String(1 - e) : "0";
            });
        }

        async function simulateArrowSwipe() {
            beginArrow();
            const maxDrag = ink.arrowMaxDrag();
            const my = token;
            await runWithToken(my, 420, (p) => updateArrowDrag(maxDrag * TD.morph.easeInOutCubic(p) * 1.04, maxDrag));
            if (!isCurrent(my)) return;
            await commitArrowToRecents();
        }

        // ---- 边缘长滑 / 普通返回 ----
        async function executeEdgeRelease(reached, pctText) {
            const my = token;
            await ink.hideSide(my, true);
            const appId = scene.state.mode === "app" ? scene.state.currentApp : scene.state.tasks[0];
            if (!reached) {
                if (scene.state.mode === "recents") {
                    const done = await closeRecentsToHome({ silent: true });
                    if (done) scene.toast("最近任务内普通 Back → 拉回桌面（带动画）");
                } else if (scene.state.mode === "app") {
                    await backToPreviousApp();
                } else {
                    scene.toast(`普通返回 Back（已在桌面，峰值 ${Math.round(pctText)}%）`);
                }
                return;
            }
            const action = store.get("long_swipe_back_action");
            if (!appId) { scene.toast("没有可处理的前台任务"); return; }
            if (action === "kill") {
                scene.removeTask(appId);
                if (scene.state.mode === "app" && scene.state.currentApp === appId) {
                    el.layerAppSettled.style.display = "none";
                    prepareShell(appId, false);
                    el.shellBg.style.opacity = "0";
                    el.shellFg.style.opacity = "0";
                    await runWithToken(nextToken(), 260, (p) => {
                        const s = TD.morph.lerp(1, 0.82, TD.morph.easeOutCubic(p));
                        el.shellOuter.style.width = W + "px";
                        el.shellOuter.style.height = H + "px";
                        el.shellOuter.style.transform = `translate3d(${W / 2 - (W * s) / 2}px, ${H / 2 - (H * s) / 2}px, 0)`;
                        el.shellOuter.style.clipPath = "none";
                        el.shellOverlay.style.opacity = String(1 - TD.morph.smoothRamp(p));
                    });
                    el.shellOverlay.style.display = "none";
                    el.shellOverlay.style.opacity = "1";
                    scene.showHome();
                } else if (scene.state.mode === "recents") {
                    scene.renderRecents();
                }
                scene.toast(`已结束 ${TD.apps.nameOf(appId)}（已从最近任务移除）`);
            } else {
                scene.toast(`已退到后台：${TD.apps.nameOf(appId)}（卡片保留在最近任务）`);
                await closeToHome({ silent: true });
            }
        }

        async function simulateLongSwipe(mode) {
            const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
            const targetPct = mode === "pass" ? threshold + 8 : threshold * 0.55;
            const side = mode === "right" ? "right" : "left";
            const my = nextToken();
            stabilizeBeforeRoute();
            ink.resetSide();
            let last = { pct: 0, reached: false };
            await runWithToken(my, 520, (p) => {
                last = ink.updateSide(side, (W * targetPct / 100) * TD.morph.easeInOutCubic(p));
            });
            if (!isCurrent(my)) return;
            await executeEdgeRelease(last.reached, last.pct);
        }

        return {
            openFromIcon, openFromCard, closeToHome, openRecents, closeRecentsToHome, backToPreviousApp,
            snapHomePage, beginHomePageDrag, updateHomePageDrag, finishHomePageDrag,
            cancelAll, pauseScenario,
            scenarios: SCENARIO_DEFS.map((d) => ({ id: d.id, group: d.group, label: d.label })),
            seekScenario, playScenario, toggleScenarioPlay, stepScenario, getScenarioState,
            onScenarioProgress: (fn) => { progressSubs.add(fn); return () => progressSubs.delete(fn); },
            beginArrow, updateArrowDrag, cancelArrow, commitArrowToRecents, commitInkToHome, commitBottomInRecents,
            simulateArrowSwipe, arrowMaxDrag: ink.arrowMaxDrag,
            updateEdgeHud: (side, px, y) => ink.updateSide(side, px, y),
            hideEdgeHud: (animate) => ink.hideSide(token, animate),
            executeEdgeRelease, simulateLongSwipe,
            setSlowFactor: (f) => { slowFactor = f; },
            getSlowFactor: () => slowFactor,
        };
    };
})();
