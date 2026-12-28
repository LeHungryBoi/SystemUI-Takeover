// 纯时间线构建器：每条路由拆成 prepare() / frame(p) / commit()。
// frame(p) 是对捕获常量的纯渲染函数（可任意顺序、任意次数拖动到任意 p 而不产生状态漂移），
// 实时播放与逐帧进度条共用同一 frame(p)，保证“看到的拖动帧 == 实际播放帧”。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});
    const { lerp, clamp01, smoothRamp, easeInOutCubic, easeOutCubic } = TD.morph;

    TD.buildTimelines = function (env) {
        const { scene, store, ink, fullBounds, applyFrame, prepareShell, setCardP, openDuration } = env;
        const { W, H, SCREEN_RADIUS } = scene;
        const el = scene.el;

        function openIcon(opts = {}) {
            const { appId = "settings", iconRectOverride = null, resetStage = false, page = 1 } = opts;
            let icon, hasSnap, innerStart, useFallback, startHomeScale, underlayIsHome;
            const tl = {
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) { scene.showHome(); scene.setHomePageImmediate(page); }
                    const info = scene.iconAnchorInfo(appId);
                    const exactIcon = iconRectOverride || (info.visible ? info.rect : null);
                    icon = exactIcon || TD.morph.fallbackIconAnchor(fullBounds);
                    useFallback = !exactIcon;
                    hasSnap = !!store.get("demo_use_snapshot");
                    innerStart = Number(store.get("demo_inner_start_scale")) || 0.66;
                    startHomeScale = scene.getHomeScale();
                    underlayIsHome = scene.state.mode === "home";
                    prepareShell(appId, hasSnap);
                    if (exactIcon && !iconRectOverride) scene.setAnchorHidden(info.iconEl, true);
                    tl.frame(0);
                },
                frame(p) {
                    applyFrame(TD.morph.computeOpen(p, icon, fullBounds, SCREEN_RADIUS, hasSnap, innerStart));
                    el.shellOverlay.style.opacity = String(useFallback ? smoothRamp(p / 0.24) : 1);
                    if (underlayIsHome) scene.setHomeScale(lerp(startHomeScale, 0.94, smoothRamp(p)));
                },
                commit() { scene.showSettledApp(appId); },
            };
            return tl;
        }

        function closeHome(opts = {}) {
            const { appId = "settings", resetStage = false, page = 1, forceMode = null } = opts;
            let icon, dissolveAtEnd, useRealLanding, switchPage, targetPage, startPage, startHomeScale, info, canUseReal, closeInnerScale;
            const tl = {
                meta: {},
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) {
                        scene.showSettledApp(appId, { record: false });
                        scene.setHomePageImmediate(page);
                        scene.setHomeScale(0.94);
                    }
                    const anchorMode = store.get("demo_icon_anchor_mode");
                    info = scene.iconAnchorInfo(appId);
                    canUseReal = anchorMode === "launcher_icon";
                    const offscreenMode = forceMode || store.get("demo_offscreen_close_mode") || "dissolve";
                    switchPage = canUseReal && !info.visible && info.iconEl != null && info.pageIndex != null && offscreenMode === "switch_page";
                    useRealLanding = canUseReal && (info.visible || switchPage);
                    icon = useRealLanding
                        ? (info.visible ? info.rect : scene.iconRectOnPage(info.iconEl, info.pageIndex))
                        : TD.morph.fallbackIconAnchor(fullBounds);
                    dissolveAtEnd = !useRealLanding;
                    startPage = scene.state.homePage;
                    targetPage = switchPage ? info.pageIndex : startPage;
                    startHomeScale = scene.getHomeScale();
                    const s = Number(store.get("demo_close_inner_scale"));
                    closeInnerScale = Number.isFinite(s) && s > 0 ? s : 0.85;
                    tl.meta = { appId, useRealLanding, switchPage, targetPage, iconPage: info.pageIndex, canUseReal, infoVisible: info.visible, closeInnerScale };

                    el.layerHome.style.display = "block";
                    prepareShell(appId, false);
                    if (useRealLanding) scene.setAnchorHidden(info.iconEl, true);
                    if (switchPage) scene.state.pageSettled = false;
                    tl.frame(0);
                    el.layerAppSettled.style.display = "none";
                },
                frame(p) {
                    applyFrame(TD.morph.computeClose(p, icon, fullBounds, SCREEN_RADIUS, false, dissolveAtEnd, closeInnerScale));
                    const e = smoothRamp(p);
                    scene.setHomeScale(lerp(startHomeScale, 1, e));
                    if (switchPage) scene.setTrackX(lerp(-startPage * W, -targetPage * W, e));
                },
                commit() {
                    if (switchPage) scene.setHomePageImmediate(targetPage);
                    else { scene.setTrackX(-startPage * W); scene.state.pageSettled = true; }
                    scene.showHome();
                },
            };
            return tl;
        }

        function homeToRecents(opts = {}) {
            const { resetStage = false } = opts;
            let startHomeScale = 1, cards = [];
            const tl = {
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) { scene.showHome(); scene.setHomePageImmediate(1); }
                    startHomeScale = scene.getHomeScale();
                    el.layerRecents.style.display = "block";
                    scene.renderRecents();
                    cards = Array.from(el.layerRecents.querySelectorAll(".recents-card"));
                    tl.frame(0);
                },
                frame(p) {
                    scene.setHomeScale(lerp(startHomeScale, 0.94, easeInOutCubic(p)));
                    scene.setScrimAlpha(Math.min(0.72, 0.72 * smoothRamp(Math.min(1, p * 1.1))));
                    cards.forEach((c, i) => {
                        const st = Math.min(0.32, i * 0.04);
                        setCardP(c, easeOutCubic(clamp01((p - st) / (1 - st))));
                    });
                },
                commit() { scene.setHomeScale(0.94); scene.showRecents(); },
            };
            return tl;
        }

        // opts.inkStart: 交互手势传入手指真实箭头尖端位置；无则取底部二段箭头末态位置
        function appToRecents(opts = {}) {
            const { appId = "spotify", resetStage = false, withArrowInk = false, inkStart = null, drawInk = false } = opts;
            const realAppId = appId || scene.state.currentApp || "spotify";
            let cardR, targetCard, preview, otherCards, targetHead, targetX, targetY;
            let startHomeScale = 1, startOther = [], chipSX = W / 2, chipSY = H - 160;
            const maxDrag = () => ink.arrowMaxDrag();
            const showInk = () => !!store.get("recents_arrow_feedback_enabled");

            function drawArrowInk(p, qMorph) {
                if (!drawInk && !withArrowInk) { ink.resetBottom(); return; }
                if (!withArrowInk) {
                    // 纯生长段（0..1 内只画前段生长）：drag 由外部封装处理
                    return;
                }
                const e = easeInOutCubic(clamp01(qMorph));
                const ix = lerp(chipSX, targetX, e);
                const iy = lerp(chipSY, targetY, e);
                const s = lerp(1, 0.32, e);
                el.inkBottom.classList.add("recents");
                el.inkBottom.setAttribute("transform", `translate(${ix} ${iy}) scale(${s}) translate(${-chipSX} ${-chipSY})`);
                el.inkBottom.style.opacity = showInk() ? String(p < 0.72 ? 1 : Math.max(0, 1 - (p - 0.72) / 0.28)) : "0";
            }

            const tl = {
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) {
                        scene.showSettledApp(realAppId, { record: false });
                        scene.setHomeScale(1);
                    } else {
                        scene.addTaskToFront(realAppId);
                    }
                    el.layerRecents.style.display = "block";
                    scene.renderRecents();
                    targetCard = scene.cardEl(realAppId);
                    preview = scene.cardPreviewEl(realAppId);
                    cardR = preview ? scene.layoutRect(preview) : { left: 40, top: 120, width: W - 80, height: 280 };
                    otherCards = Array.from(el.layerRecents.querySelectorAll(".recents-card")).filter((c) => c !== targetCard);
                    targetHead = targetCard ? targetCard.querySelector(".rc-head") : null;
                    startOther = otherCards.map((c) => (c._enterP !== undefined ? c._enterP : 1));
                    startHomeScale = scene.getHomeScale();

                    const iconEl = el.layerRecents.querySelector(`.recents-card[data-task-id="${realAppId}"] .rc-head .adaptive-icon`);
                    targetX = iconEl ? scene.layoutRect(iconEl).centerX : cardR.centerX;
                    targetY = iconEl ? scene.layoutRect(iconEl).centerY : cardR.top + 18;
                    chipSX = inkStart ? inkStart.x : W / 2;
                    chipSY = inkStart ? inkStart.y : H - 28 - Math.min(190, 18 + maxDrag() * 1.04 * 0.86);

                    if (targetCard) { targetCard.style.opacity = "1"; targetCard.style.transform = "none"; }
                    prepareShell(realAppId, false);
                    tl.frame(0);
                    if (preview) preview.style.visibility = "hidden";
                    el.layerAppSettled.style.display = "none";
                    el.layerHome.style.display = "block";
                },
                frame(p) {
                    const e = easeInOutCubic(p);
                    const l = lerp(0, cardR.left, e);
                    const t = lerp(0, cardR.top, e);
                    const w = lerp(W, cardR.width, e);
                    const h = lerp(H, cardR.height, e);
                    applyFrame({
                        shellLeft: l, shellTop: t, shellWidth: w, shellHeight: h,
                        shellCornerRadiusPx: SCREEN_RADIUS,
                        shellTopRadiusPx: lerp(SCREEN_RADIUS, 0, e),
                        shellBottomRadiusPx: lerp(SCREEN_RADIUS, 19, e),
                        innerLeft: l, innerTop: t, innerWidth: w, innerHeight: h,
                        liveAlpha: 1, snapshotAlpha: 0, iconBgAlpha: 0,
                        fgCenterX: l + w / 2, fgCenterY: t + h / 2, fgSidePx: 0, fgAlpha: 0,
                    });
                    // 进入前 Recents 不可见（幕布有效 alpha=0），从 0 加深到 0.72，绝不预跳深色幕布
                    scene.setScrimAlpha(lerp(0, 0.72, smoothRamp(p)));
                    scene.setHomeScale(lerp(startHomeScale, 0.94, smoothRamp(p)));
                    otherCards.forEach((c, i) => {
                        const st = Math.min(0.3, i * 0.035);
                        setCardP(c, lerp(startOther[i], 1, easeOutCubic(clamp01((p - st) / (1 - st)))));
                    });
                    if (targetHead) targetHead.style.opacity = String(smoothRamp(p));
                    if (withArrowInk || drawInk) drawArrowInk(p, p);
                },
                commit() { ink.resetBottom(); scene.showRecents(); },
            };
            return tl;
        }

        function recentsToHome(opts = {}) {
            const { resetStage = false } = opts;
            let cards = [], startP = [], startScrim = 0.72, startHomeScale = 0.94;
            const tl = {
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) { scene.showRecents(); scene.setHomeScale(0.94); }
                    el.layerHome.style.display = "block";
                    el.layerAppSettled.style.display = "none";
                    el.layerRecents.style.display = "block";
                    cards = Array.from(el.layerRecents.querySelectorAll(".recents-card"));
                    startP = cards.map((c) => (c._enterP !== undefined ? c._enterP : 1));
                    startScrim = scene.getScrimAlpha();
                    startHomeScale = scene.getHomeScale();
                    tl.frame(0);
                },
                frame(p) {
                    scene.setHomeScale(lerp(startHomeScale, 1, smoothRamp(p)));
                    scene.setScrimAlpha(lerp(startScrim, 0, smoothRamp(p)));
                    cards.forEach((c, i) => setCardP(c, lerp(startP[i], 0, easeInOutCubic(p))));
                },
                commit() { scene.showHome(); },
            };
            return tl;
        }

        function cardToApp(opts = {}) {
            const { appId = "maps", resetStage = false } = opts;
            let cardR, targetCard, otherCards, startOther = [], startScrim = 0.72;
            const tl = {
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) {
                        scene.state.tasks = [appId].concat(scene.state.tasks.filter((t) => t !== appId));
                        scene.showRecents();
                        scene.setHomeScale(0.94);
                    }
                    const preview = scene.cardPreviewEl(appId);
                    cardR = preview ? scene.layoutRect(preview) : null;
                    if (!cardR) {
                        // 该 App 无卡片时退化为图标打开路径（仍可由外层调用方处理）
                        tl.isFallbackIcon = true;
                        const sub = openIcon({ appId });
                        tl.prepare = sub.prepare; tl.frame = sub.frame; tl.commit = sub.commit;
                        tl.frame(0);
                        return;
                    }
                    targetCard = scene.cardEl(appId);
                    otherCards = Array.from(el.layerRecents.querySelectorAll(".recents-card")).filter((c) => c !== targetCard);
                    startOther = otherCards.map((c) => (c._enterP !== undefined ? c._enterP : 1));
                    startScrim = scene.getScrimAlpha();
                    prepareShell(appId, false);
                    tl.frame(0);
                    if (preview) preview.style.visibility = "hidden";
                },
                frame(p) {
                    const e = easeInOutCubic(p);
                    const l = lerp(cardR.left, 0, e);
                    const t = lerp(cardR.top, 0, e);
                    const w = lerp(cardR.width, W, e);
                    const h = lerp(cardR.height, H, e);
                    applyFrame({
                        shellLeft: l, shellTop: t, shellWidth: w, shellHeight: h,
                        shellCornerRadiusPx: SCREEN_RADIUS,
                        shellTopRadiusPx: lerp(0, SCREEN_RADIUS, e),
                        shellBottomRadiusPx: lerp(19, SCREEN_RADIUS, e),
                        innerLeft: l, innerTop: t, innerWidth: w, innerHeight: h,
                        liveAlpha: 1, snapshotAlpha: 0, iconBgAlpha: 0,
                        fgCenterX: l + w / 2, fgCenterY: t + h / 2, fgSidePx: 0, fgAlpha: 0,
                    });
                    scene.setScrimAlpha(lerp(startScrim, 0, smoothRamp(p)));
                    otherCards.forEach((c, i) => setCardP(c, lerp(startOther[i], 0, smoothRamp(Math.min(1, p * 1.15)))));
                    if (targetCard) targetCard.style.opacity = String(1 - smoothRamp(Math.min(1, p * 1.6)));
                },
                commit() { scene.showSettledApp(appId); },
            };
            return tl;
        }

        function backPrev(opts = {}) {
            const { fromApp = "settings", toApp = "spotify", resetStage = false } = opts;
            const tl = {
                get durationMs() { return openDuration(); },
                prepare() {
                    if (resetStage) scene.showSettledApp(fromApp, { record: false });
                    prepareShell(toApp, false);
                    tl.frame(0);
                },
                frame(p) {
                    const e = smoothRamp(p);
                    const s = lerp(1.05, 1, e);
                    applyFrame({
                        shellLeft: 0, shellTop: 0, shellWidth: W, shellHeight: H,
                        shellCornerRadiusPx: SCREEN_RADIUS,
                        innerLeft: (W - W * s) / 2, innerTop: (H - H * s) / 2, innerWidth: W * s, innerHeight: H * s,
                        liveAlpha: e, snapshotAlpha: 0, iconBgAlpha: 0,
                        fgCenterX: W / 2, fgCenterY: H / 2, fgSidePx: 0, fgAlpha: 0,
                    });
                },
                commit() { scene.showSettledApp(toApp, { record: false }); },
            };
            return tl;
        }

        // ---- 组合手势时间线（墨迹 + 过渡在同一 p 轴上，可直接 seek） ----
        function inkBottomHome() {
            const closeTl = closeHome({ appId: "settings", resetStage: true, page: 1 });
            const retractMs = 175;
            const tl = {
                get durationMs() { return retractMs + openDuration(); },
                prepare() {
                    closeTl.prepare();
                    ink.resetBottom();
                    ink.beginBottom();
                    ink.updateBottom(ink.arrowMaxDrag() * 0.55, ink.arrowMaxDrag());
                    tl.frame(0);
                },
                frame(p) {
                    const f1 = retractMs / (retractMs + openDuration());
                    if (p < f1) {
                        el.layerAppSettled.style.display = "block";
                        el.shellOverlay.style.display = "none";
                        const q = easeInOutCubic(clamp01(p / f1));
                        el.inkBottom.setAttribute("transform", `translate(0 ${q * 42})`);
                        el.inkBottom.style.opacity = String(1 - q);
                    } else {
                        ink.resetBottom();
                        el.shellOverlay.style.display = "block";
                        closeTl.frame((p - f1) / (1 - f1));
                        el.layerAppSettled.style.display = "none";
                    }
                },
                commit() { ink.resetBottom(); closeTl.commit(); },
            };
            return tl;
        }

        function inkArrowRecents() {
            const appTl = appToRecents({ appId: "spotify", resetStage: true });
            let tipX = W / 2, tipY = H - 160, tx = W / 2, ty = H / 3, inkOn = true;
            const drawFrac = 0.25; // 前 25% 画绿箭生长，后 75% 窗口缩进卡片并伴随箭束飞行
            const tl = {
                get durationMs() { return 420 * 0.5 + openDuration(); },
                prepare() {
                    appTl.prepare();
                    const maxDrag = ink.arrowMaxDrag();
                    tipX = W / 2;
                    tipY = H - 28 - Math.min(190, 18 + maxDrag * 1.04 * 0.86);
                    const iconEl = el.layerRecents.querySelector('.recents-card[data-task-id="spotify"] .rc-head .adaptive-icon');
                    const cardR = scene.cardRect("spotify");
                    tx = iconEl ? scene.layoutRect(iconEl).centerX : (cardR ? cardR.centerX : W / 2);
                    ty = iconEl ? scene.layoutRect(iconEl).centerY : (cardR ? cardR.top + 18 : H / 3);
                    inkOn = !!store.get("recents_arrow_feedback_enabled");
                    tl.frame(0);
                },
                frame(p) {
                    const maxDrag = ink.arrowMaxDrag();
                    if (p < drawFrac) {
                        // 绘制墨迹阶段：全屏 App 盖在上面，墨迹在其上方描绘生长出绿箭
                        const e = easeInOutCubic(p / drawFrac);
                        ink.updateBottom(maxDrag * e * 1.04, maxDrag);
                        el.inkBottom.style.opacity = inkOn ? "1" : "0";
                        el.shellOverlay.style.display = "none";
                        el.layerAppSettled.style.display = "block";
                    } else {
                        const q = (p - drawFrac) / (1 - drawFrac);
                        appTl.frame(q);
                        el.shellOverlay.style.display = "block";
                        el.layerAppSettled.style.display = "none";
                        const e = easeInOutCubic(q);
                        const ix = lerp(tipX, tx, e);
                        const iy = lerp(tipY, ty, e);
                        const s = lerp(1, 0.32, e);
                        el.inkBottom.classList.add("recents");
                        el.inkBottom.setAttribute("transform", `translate(${ix} ${iy}) scale(${s}) translate(${-tipX} ${-tipY})`);
                        el.inkBottom.style.opacity = inkOn ? String(q < 0.72 ? 1 : Math.max(0, 1 - (q - 0.72) / 0.28)) : "0";
                    }
                },
                commit() { ink.resetBottom(); appTl.commit(); },
            };
            return tl;
        }

        function inkSideBack(opts = {}) {
            const { side = "left" } = opts;
            let targetDrag = W * 0.42;
            return {
                get durationMs() { return 900; },
                prepare() { scene.showHome(); ink.resetSide(); targetDrag = W * 0.42; this.frame(0); },
                frame(p) {
                    const drag = targetDrag * easeOutCubic(clamp01(p / 0.55));
                    ink.updateSide(side, drag, H * 0.46);
                },
                commit() { ink.resetSide(); },
            };
        }

        function inkSideLongKill(opts = {}) {
            const { side = "left" } = opts;
            let targetDrag = W * 0.92;
            return {
                get durationMs() { return 1100; },
                prepare() {
                    const th = Number(store.get("long_swipe_back_threshold_percent")) || 80;
                    targetDrag = W * ((th + 12) / 100);
                    scene.showHome(); ink.resetSide(); this.frame(0);
                },
                frame(p) {
                    ink.updateSide(side, targetDrag * easeOutCubic(clamp01(p / 0.65)), H * 0.46);
                },
                commit() { ink.resetSide(); },
            };
        }

        return { openIcon, closeHome, homeToRecents, appToRecents, recentsToHome, cardToApp, backPrev, inkBottomHome, inkArrowRecents, inkSideBack, inkSideLongKill };
    };
})();
