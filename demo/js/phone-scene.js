// 管理模拟手机内部 DOM：桌面、Settled 实时应用层、动画外壳、网格最近任务、手势反馈层。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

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
                <div class="icon-grid" id="homeIconGrid"></div>
                <div class="page-dots"><span></span><span class="active"></span><span></span></div>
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
            homeIconGrid: document.getElementById("homeIconGrid"),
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
            settingsSubPage: false,
        };

        let toastTimer = null;

        // 桌面 4x3 网格 + dock（Settings、Spotify 等可见图标都有真实矩形供取 bounds）
        TD.apps.list.forEach((app) => {
            const b = document.createElement("button");
            b.className = "icon-cell";
            b.dataset.iconId = app.id;
            b.innerHTML = `${TD.icons.tile(app.id)}<span class="label">${app.name}</span>`;
            b.addEventListener("click", () => {
                if (root.dataset.gestureSuppress === "1") return;
                el.layerHome.style.transform = "";
                if (window.TakeoverDemo.animator) window.TakeoverDemo.animator.openFromIcon(app.id);
            });
            el.homeIconGrid.appendChild(b);
        });

        TD.apps.dock.forEach((id) => {
            const b = document.createElement("button");
            b.className = "dock-cell";
            b.dataset.dockId = id;
            b.title = TD.apps.nameOf(id);
            b.innerHTML = TD.icons.tile(id);
            b.addEventListener("click", () => {
                if (id === "phone") {
                    // 电话不在 4x3 网格里：用真实 dock 图标矩形演示“精确关回图标”
                    if (window.TakeoverDemo.animator) {
                        window.TakeoverDemo.animator.openFromIcon("phone", localRect(b));
                    }
                } else if (window.TakeoverDemo.animator) {
                    window.TakeoverDemo.animator.openFromIcon(id);
                }
            });
            el.dockRow.appendChild(b);
        });

        function localRect(node) {
            const host = root.getBoundingClientRect();
            const r = node.getBoundingClientRect();
            return TD.morph.bounds(r.left - host.left, r.top - host.top, r.width, r.height);
        }

        function iconRect(appId) {
            const cell = el.homeIconGrid.querySelector(`[data-icon-id="${appId}"] .adaptive-icon`);
            if (cell) return localRect(cell);
            const dock = el.dockRow.querySelector(`[data-dock-id="${appId}"] .adaptive-icon`);
            if (dock) return localRect(dock);
            return null;
        }

        function renderRecents() {
            const cols = String(store.get("recents_grid_columns") || "2");
            const showLabels = store.get("recents_show_app_labels");
            el.layerRecents.innerHTML = `
                <div class="recents-hdr"><h4>最近任务 · ${state.tasks.length}</h4><button class="recents-clear" id="btnClearAll">清空全部</button></div>
                <div class="recents-grid ${cols === "3" ? "cols-3" : ""}" style="grid-template-columns:repeat(${cols},1fr)">
                    ${state.tasks.map((id) => `
                        <div class="recents-card" data-task-id="${id}">
                            ${showLabels ? `<div class="rc-head">${TD.icons.tile(id)}<span>${TD.apps.nameOf(id)}</span><button class="rc-close" data-close-task="${id}">×</button></div>` : ""}
                            <div class="rc-preview"><div class="rc-preview-inner">${TD.apps.renderScreen(id)}</div></div>
                        </div>`).join("")}
                </div>
            `;
            // 把 390px 宽的模拟界面等比缩进卡片预览区（隐藏态 clientWidth 为 0 时用几何宽度兜底）
            const fallbackW = (W - 28 - 12 * (Number(cols) - 1)) / Number(cols);
            el.layerRecents.querySelectorAll(".rc-preview").forEach((pv) => {
                const inner = pv.querySelector(".rc-preview-inner");
                const cw = pv.clientWidth > 0 ? pv.clientWidth : fallbackW;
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
                card.addEventListener("click", () => {
                    if (window.TakeoverDemo.animator) window.TakeoverDemo.animator.openFromCard(card.dataset.taskId);
                });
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
            el.layerHome.style.transform = "";
            el.layerHome.style.display = "block";
            el.layerAppSettled.style.display = "none";
            el.layerAppSettled.innerHTML = "";
            el.layerRecents.style.display = "none";
            el.shellOverlay.style.display = "none";
        }

        function showSettledApp(appId) {
            state.mode = "app";
            state.currentApp = appId;
            addTaskToFront(appId);
            el.layerHome.style.display = "block";
            el.layerHome.style.transform = "";
            el.layerRecents.style.display = "none";
            el.shellOverlay.style.display = "none";
            el.layerAppSettled.innerHTML = TD.apps.renderScreen(appId);
            el.layerAppSettled.style.display = "block";
        }

        function showRecents() {
            state.mode = "recents";
            el.layerHome.style.display = "block";
            el.layerHome.style.transform = "";
            el.layerAppSettled.style.display = "none";
            el.shellOverlay.style.display = "none";
            el.layerRecents.style.display = "block";
            renderRecents();
        }

        function toast(msg) {
            const last = document.getElementById("lastActionText");
            if (last) last.textContent = msg;
            el.toast.textContent = msg;
            el.toast.classList.add("show");
            clearTimeout(toastTimer);
            toastTimer = setTimeout(() => el.toast.classList.remove("show"), 2100);
        }

        function applyPrefsToScene() {
            const showZones = store.get("long_swipe_demo_show_zones");
            document.getElementById("edgeZoneLeft").classList.toggle("hidden-zone", !showZones);
            document.getElementById("edgeZoneRight").classList.toggle("hidden-zone", !showZones);
            if (state.mode === "recents") renderRecents();
        }

        showHome();
        return {
            el, state, W, H, SCREEN_RADIUS, iconRect, localRect, cardRect: (id) => {
                const c = el.layerRecents.querySelector(`.recents-card[data-task-id="${id}"] .rc-preview`);
                return c ? localRect(c) : null;
            },
            cardHeaderIconRect: (id) => {
                const c = el.layerRecents.querySelector(`.recents-card[data-task-id="${id}"] .rc-head .adaptive-icon`);
                return c ? localRect(c) : null;
            },
            showHome, showSettledApp, showRecents, renderRecents, addTaskToFront, removeTask, toast,
            applyPrefsToScene,
        };
    };
})();
