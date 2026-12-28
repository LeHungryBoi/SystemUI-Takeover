// 管理模拟手机内部 DOM：多页桌面、Settled 实时应用层、动画外壳、网格最近任务、手势反馈层。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    const PAGE_APPS = [
        ["maps", "mail", "files", "play"],
        ["settings", "spotify", "chrome", "camera", "messages", "music", "photos", "clock"],
        ["calendar", "weather", "notes", "compass"],
    ];
    const HOME_PAGE_COUNT = PAGE_APPS.length;
    const DEFAULT_HOME_PAGE = 1;

    TD.createPhoneScene = function (store) {
        const root = document.getElementById("phoneScreen");
        const W = root.clientWidth || 390;
        const H = root.clientHeight || 858;
        const SCREEN_RADIUS = 44;

        root.innerHTML = `
            <div id="wallpaper"></div>
            <div class="layer" id="layerHome">
                <div class="home-clock-widget">
                    <div><div class="wc-time">14:30</div><div class="wc-date">12月27日 周日</div></div>
                    <div class="wc-weather">⛅ 21°<br><small style="opacity:.8">多云 · 微风</small></div>
                </div>
                <div class="home-pages-viewport" id="homePagesViewport">
                    <div id="homePagesTrack"></div>
                </div>
                <div class="page-dots" id="pageDots">${PAGE_APPS.map((_, i) => `<span data-page="${i}" title="第 ${i + 1} 页"></span>`).join("")}</div>
                <div class="dock-row" id="dockRow"></div>
                <div class="gesture-pill"></div>
            </div>
            <div class="layer" id="layerRecents" style="display:none"></div>
            <div class="layer" id="layerAppSettled" style="display:none"></div>
            <div id="shellOverlay">
                <div id="shellOuter">
                    <div class="shell-bg"></div>
                    <div class="shell-snap"></div>
                    <div class="shell-live"></div>
                    <div id="shellFg"></div>
                </div>
            </div>
            <svg id="gestureInk" viewBox="0 0 390 858" aria-hidden="true">
                <g id="inkBottom" class="ink-group">
                    <path class="ink-glow" id="inkBottomGlow" pathLength="1"/>
                    <path class="ink-stroke" id="inkBottomStem" pathLength="1"/>
                    <path class="ink-stroke" id="inkBottomHead"/>
                    <path class="ink-stroke ink-chev" id="inkBottomChev1" pathLength="1"/>
                    <path class="ink-stroke ink-chev chev-delay" id="inkBottomChev2" pathLength="1"/>
                </g>
                <g id="inkSide" class="ink-group">
                    <path class="ink-glow" id="inkSideGlow" pathLength="1"/>
                    <path class="ink-stroke" id="inkSideStem" pathLength="1"/>
                    <path class="ink-stroke" id="inkSideHead"/>
                    <path class="ink-stroke" id="inkSideExtra"/>
                    <g id="inkSideSparks">
                        ${Array.from({ length: 8 }, () => `<path class="ink-stroke spark-line"/>`).join("")}
                    </g>
                </g>
            </svg>
            <div class="edge-zone left" id="edgeZoneLeft"></div>
            <div class="edge-zone right" id="edgeZoneRight"></div>
            <div class="status-bar"><span>14:30</span><span>5G ▰ 100%</span></div>
            <div class="punch-hole"></div>
            <div class="gesture-bar-zone" id="gestureBarZone"></div>
            <div class="toast-banner" id="phoneToast"></div>
        `;

        const el = {
            root,
            layerHome: document.getElementById("layerHome"),
            homePagesTrack: document.getElementById("homePagesTrack"),
            pageDots: Array.from(root.querySelectorAll("#pageDots span")),
            dockRow: document.getElementById("dockRow"),
            layerRecents: document.getElementById("layerRecents"),
            layerAppSettled: document.getElementById("layerAppSettled"),
            shellOverlay: document.getElementById("shellOverlay"),
            shellOuter: document.getElementById("shellOuter"),
            shellBg: root.querySelector(".shell-bg"),
            shellSnap: root.querySelector(".shell-snap"),
            shellLive: root.querySelector(".shell-live"),
            shellFg: document.getElementById("shellFg"),
            inkBottom: document.getElementById("inkBottom"),
            inkBottomGlow: document.getElementById("inkBottomGlow"),
            inkBottomStem: document.getElementById("inkBottomStem"),
            inkBottomHead: document.getElementById("inkBottomHead"),
            inkBottomChev1: document.getElementById("inkBottomChev1"),
            inkBottomChev2: document.getElementById("inkBottomChev2"),
            inkSide: document.getElementById("inkSide"),
            inkSideGlow: document.getElementById("inkSideGlow"),
            inkSideStem: document.getElementById("inkSideStem"),
            inkSideHead: document.getElementById("inkSideHead"),
            inkSideExtra: document.getElementById("inkSideExtra"),
            sideSparks: Array.from(document.querySelectorAll("#inkSideSparks .spark-line")),
            toast: document.getElementById("phoneToast"),
        };

        const state = {
            mode: "home", // home | app | recents
            currentApp: null,
            tasks: ["spotify", "settings", "chrome", "maps", "music", "camera"],
            homePage: DEFAULT_HOME_PAGE,
            pageSettled: true,
            backStack: [],
        };

        let homeScale = 1;
        let trackX = -DEFAULT_HOME_PAGE * W;
        let scrimAlpha = 0.72;
        const hiddenAnchorEls = new Set();
        let toastTimer = null;

        function setHomeScale(s) {
            homeScale = s;
            el.layerHome.style.transform = s === 1 ? "" : `scale(${s})`;
        }
        function getHomeScale() { return homeScale; }

        function setTrackX(x) {
            trackX = x;
            el.homePagesTrack.style.transform = `translate3d(${x}px, 0, 0)`;
        }
        function getTrackX() { return trackX; }

        function setScrimAlpha(a) {
            scrimAlpha = a;
            el.layerRecents.style.background = `rgba(10, 15, 24, ${a.toFixed(4)})`;
            el.layerRecents.style.backdropFilter = `blur(${((8 * a) / 0.72).toFixed(2)}px)`;
        }
        function getScrimAlpha() { return scrimAlpha; }

        function updatePageDots() {
            el.pageDots.forEach((d) => d.classList.toggle("active", Number(d.dataset.page) === state.homePage));
        }

        // ---- 几何：不随 hover / 父层 scale 变化的布局矩形（相对 #phoneScreen） ----
        function rawLayoutRect(node) {
            // display:none 祖先下的元素 offset 全为 0：在同一同步 JS 帧内临时恢复布局量取再原样还原（浏览器不会绘制中间态）
            const hidden = [];
            const prev = [];
            let p = node;
            while (p && p !== document.body) {
                if (p.style.display === "none" || window.getComputedStyle(p).display === "none") {
                    hidden.push(p);
                    prev.push(p.style.display);
                }
                p = p.parentElement;
            }
            hidden.forEach((n) => { n.style.display = "block"; });
            let r;
            try {
                let x = 0, y = 0, n = node;
                while (n && n !== root) {
                    x += n.offsetLeft || 0;
                    y += n.offsetTop || 0;
                    n = n.offsetParent;
                }
                r = TD.morph.bounds(x, y, node.offsetWidth, node.offsetHeight);
            } finally {
                hidden.forEach((n, i) => { n.style.display = prev[i]; });
            }
            return r;
        }

        // 静止态屏幕坐标：轨道处于 -homePage*W 时图标所在的屏幕位置（不受 layerHome 当前 scale 影响）
        function layoutRect(node) {
            const r = rawLayoutRect(node);
            if (el.homePagesTrack.contains(node)) {
                return TD.morph.bounds(r.left - state.homePage * W, r.top, r.width, r.height);
            }
            return r;
        }

        function iconRectOnPage(iconEl, pageIdx) {
            const r = rawLayoutRect(iconEl);
            return TD.morph.bounds(r.left - pageIdx * W, r.top, r.width, r.height);
        }

        function localRect(node) {
            const host = root.getBoundingClientRect();
            const r = node.getBoundingClientRect();
            return TD.morph.bounds(r.left - host.left, r.top - host.top, r.width, r.height);
        }

        function iconAnchorInfo(appId) {
            let offscreenPage = null;
            let offscreenIconEl = null;
            const cells = Array.from(root.querySelectorAll(`.icon-cell[data-icon-id="${appId}"]`));
            for (const cell of cells) {
                const pageIdx = Number(cell.closest(".home-page").dataset.pageIndex);
                const ic = cell.querySelector(".adaptive-icon");
                if (pageIdx === state.homePage && state.pageSettled) {
                    return { rect: layoutRect(ic), visible: true, iconEl: ic, pageIndex: pageIdx, inDock: false };
                }
                if (offscreenPage === null) { offscreenPage = pageIdx; offscreenIconEl = ic; }
            }
            // Dock 图标在任意页可见
            const dockCell = el.dockRow.querySelector(`[data-dock-id="${appId}"]`);
            if (dockCell) {
                const ic = dockCell.querySelector(".adaptive-icon");
                return { rect: layoutRect(ic), visible: true, iconEl: ic, pageIndex: state.homePage, inDock: true };
            }
            return { rect: null, visible: false, iconEl: offscreenIconEl, pageIndex: offscreenPage, inDock: false };
        }

        function iconRect(appId) {
            const info = iconAnchorInfo(appId);
            return info.visible ? info.rect : null;
        }

        function setAnchorHidden(iconEl, hide) {
            if (!iconEl) return;
            if (hide) {
                iconEl.style.visibility = "hidden";
                hiddenAnchorEls.add(iconEl);
            } else {
                iconEl.style.visibility = "";
                hiddenAnchorEls.delete(iconEl);
            }
        }

        function restoreAllAnchors() {
            hiddenAnchorEls.forEach((n) => { n.style.visibility = ""; });
            hiddenAnchorEls.clear();
        }

        // ---- 构建 3 页桌面与 Dock ----
        PAGE_APPS.forEach((ids, pageIdx) => {
            const page = document.createElement("div");
            page.className = "home-page";
            page.dataset.pageIndex = String(pageIdx);
            page.style.left = (pageIdx * W) + "px";
            const grid = document.createElement("div");
            grid.className = "icon-grid";
            ids.forEach((id) => {
                const b = document.createElement("button");
                b.className = "icon-cell";
                b.dataset.iconId = id;
                b.innerHTML = `${TD.icons.tile(id)}<span class="label">${TD.apps.nameOf(id)}</span>`;
                b.addEventListener("click", () => {
                    if (root.dataset.gestureSuppress === "1") return;
                    if (window.TakeoverDemo.animator) window.TakeoverDemo.animator.openFromIcon(id);
                });
                grid.appendChild(b);
            });
            page.appendChild(grid);
            el.homePagesTrack.appendChild(page);
        });

        TD.apps.dock.forEach((id) => {
            const b = document.createElement("button");
            b.className = "dock-cell";
            b.dataset.dockId = id;
            b.title = TD.apps.nameOf(id);
            b.innerHTML = TD.icons.tile(id);
            b.addEventListener("click", () => {
                if (root.dataset.gestureSuppress === "1") return;
                if (window.TakeoverDemo.animator) window.TakeoverDemo.animator.openFromIcon(id);
            });
            el.dockRow.appendChild(b);
        });

        el.pageDots.forEach((dot) => {
            dot.addEventListener("click", (e) => {
                e.stopPropagation();
                if (window.TakeoverDemo.animator) {
                    window.TakeoverDemo.animator.snapHomePage(Number(dot.dataset.page));
                }
            });
        });

        function setHomePageImmediate(pageIdx) {
            state.homePage = Math.max(0, Math.min(HOME_PAGE_COUNT - 1, pageIdx));
            state.pageSettled = true;
            setTrackX(-state.homePage * W);
            updatePageDots();
        }

        function renderRecents() {
            const cols = String(store.get("recents_grid_columns") || "2");
            const showLabels = store.get("recents_show_app_labels");
            el.layerRecents.innerHTML = `
                <div class="recents-hdr"><h4>最近任务 · ${state.tasks.length}</h4><button class="recents-clear" id="btnClearAll">清空全部</button></div>
                <div class="recents-grid ${cols === "3" ? "cols-3" : ""}" style="grid-template-columns:repeat(${cols},1fr)">
                    ${state.tasks.map((id) => `
                        <div class="recents-card" data-task-id="${id}" style="opacity:1;transform:none">
                            ${showLabels ? `<div class="rc-head">${TD.icons.tile(id)}<span>${TD.apps.nameOf(id)}</span><button class="rc-close" data-close-task="${id}">×</button></div>` : ""}
                            <div class="rc-preview"><div class="rc-preview-inner">${TD.apps.renderScreen(id)}</div></div>
                        </div>`).join("")}
                </div>
            `;
            const fallbackW = (W - 28 - 12 * (Number(cols) - 1)) / Number(cols);
            el.layerRecents.querySelectorAll(".rc-preview").forEach((pv) => {
                const inner = pv.querySelector(".rc-preview-inner");
                const cw = pv.getBoundingClientRect().width || fallbackW;
                inner.style.transform = `scale(${cw / 390})`;
            });

            el.layerRecents.querySelector("#btnClearAll").addEventListener("click", (e) => {
                e.stopPropagation();
                state.tasks = [];
                renderRecents();
                toast("已清空最近任务");
            });
            el.layerRecents.querySelectorAll("[data-close-task]").forEach((btn) => {
                btn.addEventListener("click", (e) => {
                    e.stopPropagation();
                    removeTask(btn.dataset.closeTask);
                    renderRecents();
                    toast(`已关闭任务：${TD.apps.nameOf(btn.dataset.closeTask)}`);
                });
            });
            el.layerRecents.querySelectorAll(".recents-card").forEach((card) => {
                card._enterP = 1;
                card.addEventListener("click", () => {
                    if (root.dataset.gestureSuppress === "1") return;
                    if (window.TakeoverDemo.animator) window.TakeoverDemo.animator.openFromCard(card.dataset.taskId);
                });
            });
        }

        function resetRecentsStyles() {
            el.layerRecents.style.background = "";
            el.layerRecents.style.backdropFilter = "";
            scrimAlpha = 0.72;
            el.layerRecents.querySelectorAll(".recents-card").forEach((card) => {
                card._enterP = 1;
                card.style.opacity = "1";
                card.style.transform = "none";
                const pv = card.querySelector(".rc-preview");
                if (pv) pv.style.visibility = "";
                const head = card.querySelector(".rc-head");
                if (head) head.style.opacity = "";
            });
        }

        function addTaskToFront(id) {
            state.tasks = [id].concat(state.tasks.filter((t) => t !== id));
        }

        function removeTask(id) {
            state.tasks = state.tasks.filter((t) => t !== id);
        }

        function showHome() {
            state.mode = "home";
            state.currentApp = null;
            setHomeScale(1);
            el.layerHome.style.opacity = "";
            el.layerHome.style.display = "block";
            el.layerAppSettled.style.display = "none";
            el.layerAppSettled.innerHTML = "";
            el.layerRecents.style.display = "none";
            resetRecentsStyles();
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            restoreAllAnchors();
        }

        function showSettledApp(appId, opts = {}) {
            if (opts.record !== false && state.currentApp && state.currentApp !== appId) {
                state.backStack.push(state.currentApp);
                if (state.backStack.length > 12) state.backStack.shift();
            }
            state.mode = "app";
            state.currentApp = appId;
            addTaskToFront(appId);
            el.layerHome.style.display = "none";
            el.layerHome.style.transform = homeScale === 1 ? "" : `scale(${homeScale})`;
            el.layerRecents.style.display = "none";
            resetRecentsStyles();
            el.layerAppSettled.innerHTML = TD.apps.renderScreen(appId);
            el.layerAppSettled.style.display = "block";
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            restoreAllAnchors();
        }

        // 最终稳定态进入最近任务（也可用于中断恢复）：保留当前 homeScale 与 scrimAlpha 调用方负责收尾
        function showRecents() {
            state.mode = "recents";
            el.layerHome.style.display = "block";
            el.layerAppSettled.style.display = "none";
            el.layerRecents.style.display = "block";
            renderRecents();
            el.shellOverlay.style.display = "none";
            el.shellOverlay.style.opacity = "1";
            restoreAllAnchors();
        }

        function cardPreviewEl(appId) {
            return el.layerRecents.querySelector(`.recents-card[data-task-id="${appId}"] .rc-preview`);
        }

        function cardEl(appId) {
            return el.layerRecents.querySelector(`.recents-card[data-task-id="${appId}"]`);
        }

        function toast(msg) {
            const last = document.getElementById("lastActionText");
            if (last) last.textContent = msg;
            el.toast.textContent = msg;
            el.toast.classList.add("show");
            clearTimeout(toastTimer);
            toastTimer = setTimeout(() => el.toast.classList.remove("show"), 2600);
        }

        function applyPrefsToScene() {
            const showZones = store.get("long_swipe_demo_show_zones");
            document.getElementById("edgeZoneLeft").classList.toggle("hidden-zone", !showZones);
            document.getElementById("edgeZoneRight").classList.toggle("hidden-zone", !showZones);
            if (state.mode === "recents") renderRecents();
        }

        setHomePageImmediate(DEFAULT_HOME_PAGE);
        showHome();
        return {
            el, state, W, H, SCREEN_RADIUS,
            layoutRect, localRect, iconRect, iconAnchorInfo, iconRectOnPage,
            setAnchorHidden, restoreAllAnchors,
            setHomeScale, getHomeScale, setTrackX, getTrackX, setHomePageImmediate, updatePageDots,
            setScrimAlpha, getScrimAlpha, resetRecentsStyles,
            cardRect: (id) => { const c = cardPreviewEl(id); return c ? layoutRect(c) : null; },
            cardPreviewEl, cardEl,
            showHome, showSettledApp, showRecents, renderRecents, addTaskToFront, removeTask, toast,
            applyPrefsToScene,
            homePageCount: HOME_PAGE_COUNT,
        };
    };
})();
