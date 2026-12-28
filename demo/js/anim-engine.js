// 动画编排引擎：像素级图标锚点开关壳、多页桌面滑动、四方向空间连续最近任务过渡，以及手势确认后的动作分发。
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

        // 不自动递增 token 的时间线播放（同一手势的子步骤与并行动画共享 token）；首帧同步绘制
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

        // 新路由开始前的幂等整理：只恢复当前逻辑态应有的图层，不把未完成的临时态硬切回另一屏
        function stabilizeBeforeRoute() {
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
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            ink.resetBottom();
            ink.resetSide();
            scene.restoreAllAnchors();
            if (scene.state.mode === "home") scene.setHomeScale(1);
        }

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

        function openDuration() { return Number(store.get("app_transition_duration_ms")) || 380; }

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

        function beginHomePageDrag() {
            nextToken();
            stabilizeBeforeRoute();
            scene.state.pageSettled = false;
        }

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

        // ---- App 打开 / 关闭：首末帧像素级对齐真图标（无阴影差、无图标叠层、无 hover 偏移） ----
        async function openFromIcon(appId, iconRectOverride) {
            const my = nextToken();
            stabilizeBeforeRoute();
            ink.resetBottom();
            const info = scene.iconAnchorInfo(appId);
            const exactIcon = iconRectOverride || (info.visible ? info.rect : null);
            const icon = exactIcon || TD.morph.fallbackIconAnchor(fullBounds);
            const hasSnap = !!store.get("demo_use_snapshot");
            const innerStart = Number(store.get("demo_inner_start_scale")) || 0.66;

            if (!store.get("app_transition_scale_rotate_enabled")) {
                scene.showSettledApp(appId);
                scene.toast("过渡开关已关闭：直接打开 " + TD.apps.nameOf(appId));
                return;
            }

            const underlayIsHome = scene.state.mode === "home";
            const startHomeScale = scene.getHomeScale();
            prepareShell(appId, hasSnap);
            if (exactIcon && !iconRectOverride) scene.setAnchorHidden(info.iconEl, true);
            applyFrame(TD.morph.computeOpen(0, icon, fullBounds, SCREEN_RADIUS, hasSnap, innerStart));
            if (!exactIcon) el.shellOverlay.style.opacity = "0";

            const ok = await runWithToken(my, openDuration(), (p) => {
                applyFrame(TD.morph.computeOpen(p, icon, fullBounds, SCREEN_RADIUS, hasSnap, innerStart));
                if (!exactIcon) el.shellOverlay.style.opacity = String(TD.morph.smoothRamp(p / 0.24));
                if (underlayIsHome) scene.setHomeScale(TD.morph.lerp(startHomeScale, 0.94, TD.morph.smoothRamp(p)));
            });
            if (!ok || !isCurrent(my)) return false;
            el.shellOverlay.style.opacity = "1";
            scene.showSettledApp(appId);
            scene.toast("打开 " + TD.apps.nameOf(appId));
            return true;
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
            const anchorMode = store.get("demo_icon_anchor_mode");
            const info = scene.iconAnchorInfo(appId);
            const canUseReal = anchorMode === "launcher_icon";
            const offscreenMode = store.get("demo_offscreen_close_mode") || "dissolve";
            const switchPage = canUseReal && !info.visible && info.iconEl != null && info.pageIndex != null && offscreenMode === "switch_page";
            const useRealLanding = canUseReal && (info.visible || switchPage);
            const icon = useRealLanding
                ? (info.visible ? info.rect : scene.iconRectOnPage(info.iconEl, info.pageIndex))
                : TD.morph.fallbackIconAnchor(fullBounds);
            const dissolveAtEnd = !useRealLanding;
            const startPage = scene.state.homePage;
            const targetPage = switchPage ? info.pageIndex : startPage;
            const startHomeScale = scene.getHomeScale();

            // 桌面先垫底（此刻被全屏不透明外壳完全盖住，不可见），首帧绘制后再隐藏旧 App 层
            el.layerHome.style.display = "block";
            prepareShell(appId, false);
            if (useRealLanding) scene.setAnchorHidden(info.iconEl, true);
            applyFrame(TD.morph.computeClose(0, icon, fullBounds, SCREEN_RADIUS, false, dissolveAtEnd));
            el.layerAppSettled.style.display = "none";

            const ok = await runWithToken(my, openDuration(), (p) => {
                applyFrame(TD.morph.computeClose(p, icon, fullBounds, SCREEN_RADIUS, false, dissolveAtEnd));
                const e = TD.morph.smoothRamp(p);
                scene.setHomeScale(TD.morph.lerp(startHomeScale, 1, e));
                if (switchPage) {
                    scene.state.pageSettled = false;
                    scene.setTrackX(TD.morph.lerp(-startPage * W, -targetPage * W, e));
                }
            });
            if (!ok || !isCurrent(my)) return false;
            if (switchPage) scene.setHomePageImmediate(targetPage);
            scene.showHome();
            if (!opts.silent) {
                if (useRealLanding && switchPage) scene.toast(`图标在第 ${targetPage + 1} 页 → 平滑滑到该页并精确收拢`);
                else if (useRealLanding) scene.toast(`关闭 ${TD.apps.nameOf(appId)}（精确回到当前图标位置）`);
                else if (canUseReal && !info.visible && info.pageIndex != null) scene.toast(`图标不在当前页（在第 ${info.pageIndex + 1} 页）→ 当前页收拢溶解，不跳页`);
                else scene.toast(`关闭 ${TD.apps.nameOf(appId)}（兜底位置·末段溶解）`);
            }
            return true;
        }

        // ---- 最近任务内部空间连续路由（共享外部 token my） ----
        async function playHomeToRecents(my) {
            const startHomeScale = scene.getHomeScale();
            el.layerRecents.style.display = "block";
            scene.renderRecents();
            const cards = Array.from(el.layerRecents.querySelectorAll(".recents-card"));
            scene.setScrimAlpha(0);
            cards.forEach((c) => setCardP(c, 0));

            const ok = await runWithToken(my, openDuration(), (p) => {
                scene.setHomeScale(TD.morph.lerp(startHomeScale, 0.94, TD.morph.easeInOutCubic(p)));
                scene.setScrimAlpha(Math.min(0.72, 0.72 * TD.morph.smoothRamp(p * 1.1)));
                cards.forEach((c, i) => {
                    const st = Math.min(0.32, i * 0.04);
                    setCardP(c, TD.morph.easeOutCubic(TD.morph.clamp01((p - st) / (1 - st))));
                });
            });
            if (!ok || !isCurrent(my)) return false;
            scene.showRecents();
            return true;
        }

        async function playAppToRecents(my, appId, opts = {}) {
            scene.addTaskToFront(appId);
            el.layerRecents.style.display = "block";
            scene.renderRecents();
            const targetCard = scene.cardEl(appId);
            const preview = scene.cardPreviewEl(appId);
            const cardR = preview ? scene.layoutRect(preview) : { left: 40, top: 120, width: W - 80, height: 280 };
            const otherCards = Array.from(el.layerRecents.querySelectorAll(".recents-card")).filter((c) => c !== targetCard);
            const targetHead = targetCard ? targetCard.querySelector(".rc-head") : null;
            const startScrim = scene.getScrimAlpha();
            const startHomeScale = scene.getHomeScale();
            const startOther = otherCards.map((c) => (c._enterP !== undefined ? c._enterP : 1));

            if (targetCard) { targetCard.style.opacity = "1"; targetCard.style.transform = "none"; }
            prepareShell(appId, false);

            const frame = (p) => {
                const e = TD.morph.easeInOutCubic(p);
                const l = TD.morph.lerp(0, cardR.left, e);
                const t = TD.morph.lerp(0, cardR.top, e);
                const w = TD.morph.lerp(W, cardR.width, e);
                const h = TD.morph.lerp(H, cardR.height, e);
                applyFrame({
                    shellLeft: l, shellTop: t, shellWidth: w, shellHeight: h,
                    shellCornerRadiusPx: SCREEN_RADIUS,
                    shellTopRadiusPx: TD.morph.lerp(SCREEN_RADIUS, 0, e),
                    shellBottomRadiusPx: TD.morph.lerp(SCREEN_RADIUS, 19, e),
                    innerLeft: l, innerTop: t, innerWidth: w, innerHeight: h,
                    liveAlpha: 1, snapshotAlpha: 0, iconBgAlpha: 0,
                    fgCenterX: l + w / 2, fgCenterY: t + h / 2, fgSidePx: 0, fgAlpha: 0,
                });
                scene.setScrimAlpha(TD.morph.lerp(startScrim, 0.72, TD.morph.smoothRamp(p)));
                scene.setHomeScale(TD.morph.lerp(startHomeScale, 0.94, TD.morph.smoothRamp(p)));
                otherCards.forEach((c, i) => {
                    const st = Math.min(0.3, i * 0.035);
                    setCardP(c, TD.morph.lerp(startOther[i], 1, TD.morph.easeOutCubic(TD.morph.clamp01((p - st) / (1 - st)))));
                });
                if (targetHead) targetHead.style.opacity = String(TD.morph.smoothRamp(p));
                if (opts.extraFrame) opts.extraFrame(p);
            };

            frame(0);
            if (preview) preview.style.visibility = "hidden";
            el.layerAppSettled.style.display = "none";
            el.layerHome.style.display = "block";

            const ok = await runWithToken(my, openDuration(), frame);
            if (!ok || !isCurrent(my)) return false;
            scene.showRecents();
            return true;
        }

        async function playRecentsToHome(my) {
            el.layerHome.style.display = "block";
            el.layerAppSettled.style.display = "none";
            el.layerRecents.style.display = "block";
            const cards = Array.from(el.layerRecents.querySelectorAll(".recents-card"));
            const startP = cards.map((c) => (c._enterP !== undefined ? c._enterP : 1));
            const startScrim = scene.getScrimAlpha();
            const startHomeScale = scene.getHomeScale();

            const ok = await runWithToken(my, openDuration(), (p) => {
                scene.setHomeScale(TD.morph.lerp(startHomeScale, 1, TD.morph.smoothRamp(p)));
                scene.setScrimAlpha(TD.morph.lerp(startScrim, 0, TD.morph.smoothRamp(p)));
                cards.forEach((c, i) => setCardP(c, TD.morph.lerp(startP[i], 0, TD.morph.easeInOutCubic(p))));
            });
            if (!ok || !isCurrent(my)) return false;
            scene.showHome();
            return true;
        }

        async function playCardToApp(my, appId) {
            const preview = scene.cardPreviewEl(appId);
            const cardR = preview ? scene.layoutRect(preview) : null;
            if (!cardR) { await openFromIcon(appId); return false; }
            const targetCard = scene.cardEl(appId);
            const otherCards = Array.from(el.layerRecents.querySelectorAll(".recents-card")).filter((c) => c !== targetCard);
            const startOther = otherCards.map((c) => (c._enterP !== undefined ? c._enterP : 1));
            const startScrim = scene.getScrimAlpha();

            prepareShell(appId, false);
            const frame = (p) => {
                const e = TD.morph.easeInOutCubic(p);
                const l = TD.morph.lerp(cardR.left, 0, e);
                const t = TD.morph.lerp(cardR.top, 0, e);
                const w = TD.morph.lerp(cardR.width, W, e);
                const h = TD.morph.lerp(cardR.height, H, e);
                applyFrame({
                    shellLeft: l, shellTop: t, shellWidth: w, shellHeight: h,
                    shellCornerRadiusPx: SCREEN_RADIUS,
                    shellTopRadiusPx: TD.morph.lerp(0, SCREEN_RADIUS, e),
                    shellBottomRadiusPx: TD.morph.lerp(19, SCREEN_RADIUS, e),
                    innerLeft: l, innerTop: t, innerWidth: w, innerHeight: h,
                    liveAlpha: 1, snapshotAlpha: 0, iconBgAlpha: 0,
                    fgCenterX: l + w / 2, fgCenterY: t + h / 2, fgSidePx: 0, fgAlpha: 0,
                });
                scene.setScrimAlpha(TD.morph.lerp(startScrim, 0, TD.morph.smoothRamp(p)));
                otherCards.forEach((c, i) => setCardP(c, TD.morph.lerp(startOther[i], 0, TD.morph.smoothRamp(Math.min(1, p * 1.15)))));
                if (targetCard) targetCard.style.opacity = String(1 - TD.morph.smoothRamp(Math.min(1, p * 1.6)));
            };
            frame(0);
            if (preview) preview.style.visibility = "hidden";

            const ok = await runWithToken(my, openDuration(), frame);
            if (!ok || !isCurrent(my)) return false;
            scene.showSettledApp(appId);
            return true;
        }

        // ---- 公开路由入口 ----
        async function openFromCard(appId) {
            const my = nextToken();
            stabilizeBeforeRoute();
            if (!store.get("app_transition_scale_rotate_enabled")) { scene.showSettledApp(appId); return true; }
            const ok = await playCardToApp(my, appId);
            if (ok) scene.toast("从卡片原地展开 → " + TD.apps.nameOf(appId));
            return ok;
        }

        async function openRecents(opts = {}) {
            if (scene.state.mode === "recents") return false;
            const my = nextToken();
            stabilizeBeforeRoute();
            let ok = false;
            if (scene.state.mode === "app") {
                ok = await playAppToRecents(my, scene.state.currentApp);
                if (ok && !opts.silent) scene.toast("进入最近任务（App → Recent 连续缩进）");
            } else {
                ok = await playHomeToRecents(my);
                if (ok && !opts.silent) scene.toast("进入最近任务（桌面退后，卡片推进浮现）");
            }
            return ok;
        }

        async function closeRecentsToHome(opts = {}) {
            if (scene.state.mode !== "recents") return false;
            const my = nextToken();
            stabilizeBeforeRoute();
            const ok = await playRecentsToHome(my);
            if (ok && !opts.silent) scene.toast("最近任务 → 桌面（空间反序收回）");
            return ok;
        }

        // App 内普通边缘 Back：回到上一个打开的 App（无历史则走 Default 关回桌面）
        async function backToPreviousApp() {
            const target = scene.state.backStack.pop() || null;
            if (!target) {
                await closeToHome({ silent: true });
                scene.toast("普通 Back：无更早应用，关回桌面");
                return;
            }
            const my = nextToken();
            stabilizeBeforeRoute();
            prepareShell(target, false);
            const ok = await runWithToken(my, Math.min(openDuration(), 1400), (p) => {
                const e = TD.morph.smoothRamp(p);
                const s = TD.morph.lerp(1.05, 1, e);
                applyFrame({
                    shellLeft: 0, shellTop: 0, shellWidth: W, shellHeight: H,
                    shellCornerRadiusPx: SCREEN_RADIUS,
                    innerLeft: (W - W * s) / 2, innerTop: (H - H * s) / 2, innerWidth: W * s, innerHeight: H * s,
                    liveAlpha: e, snapshotAlpha: 0, iconBgAlpha: 0,
                    fgCenterX: W / 2, fgCenterY: H / 2, fgSidePx: 0, fgAlpha: 0,
                });
            });
            if (!ok || !isCurrent(my)) return;
            scene.showSettledApp(target, { record: false });
            scene.toast(`普通 Back → 返回上一个应用：${TD.apps.nameOf(target)}`);
        }

        // ---- 底部手势与动作分发 ----
        function beginArrow() {
            nextToken();
            stabilizeBeforeRoute();
            ink.beginBottom();
        }

        function updateArrowDrag(dragPx, maxDragPx) { return ink.updateBottom(dragPx, maxDragPx); }

        async function cancelArrow() {
            const my = nextToken();
            await ink.cancelBottom(my);
        }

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
            if (wasHome && isCurrent(my)) scene.toast("已在桌面（第一段上滑）");
        }

        // 最近任务内：底部短上滑与二段长上滑（绿箭）都关闭最近任务回桌面（带 Recent → Launcher 动画）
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
            const chipSX = ink.bottomTip.x;
            const chipSY = ink.bottomTip.y;
            const showInk = store.get("recents_arrow_feedback_enabled");

            if (scene.state.mode === "app") {
                const appId = scene.state.currentApp;
                el.layerRecents.style.display = "block";
                scene.renderRecents();
                const iconEl = el.layerRecents.querySelector(`.recents-card[data-task-id="${appId}"] .rc-head .adaptive-icon`);
                const cardPreview = scene.cardPreviewEl(appId);
                const cardR = cardPreview ? scene.layoutRect(cardPreview) : null;
                const targetX = iconEl ? scene.layoutRect(iconEl).centerX : (cardR ? cardR.centerX : W / 2);
                const targetY = iconEl ? scene.layoutRect(iconEl).centerY : (cardR ? cardR.top + 18 : H / 3);

                const ok = await playAppToRecents(my, appId, {
                    extraFrame: (raw) => {
                        const p = TD.morph.easeInOutCubic(raw);
                        const ix = TD.morph.lerp(chipSX, targetX, p);
                        const iy = TD.morph.lerp(chipSY, targetY, p);
                        const s = TD.morph.lerp(1, 0.32, p);
                        el.inkBottom.setAttribute("transform", `translate(${ix} ${iy}) scale(${s}) translate(${-chipSX} ${-chipSY})`);
                        el.inkBottom.style.opacity = showInk ? String(raw < 0.72 ? 1 : Math.max(0, 1 - (raw - 0.72) / 0.28)) : "0";
                    },
                });
                ink.resetBottom();
                if (ok) scene.toast("第二段上滑：App 窗口连续缩进最近任务卡片");
            } else {
                const ok = await Promise.all([
                    playHomeToRecents(my),
                    runWithToken(my, openDuration() * 0.45, (p) => {
                        const e = TD.morph.easeInOutCubic(p);
                        el.inkBottom.setAttribute("transform", `translate(0 ${-e * 40}) scale(${1 - e * 0.5})`);
                        el.inkBottom.style.opacity = showInk ? String(1 - e) : "0";
                    }),
                ]);
                ink.resetBottom();
                if (ok[0] && isCurrent(my)) scene.toast("第二段上滑：桌面退后进最近任务");
            }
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
            cancelAll,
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
