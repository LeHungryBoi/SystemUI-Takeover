// 逐帧命令与进度条面板：直接选场景、拖进度条、±1% 步进或播放/暂停，无需模拟手势拖拽。
// 同时暴露 window.TD.demoCtl 命令接口给外部脚本/Agent 直接调用。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    TD.createScrubPanel = function (animator) {
        const root = document.getElementById("scrubDock");
        const scenarios = animator.scenarios;
        const groups = [];
        scenarios.forEach((s) => {
            let g = groups.find((x) => x.name === s.group);
            if (!g) { g = { name: s.group, items: [] }; groups.push(g); }
            g.items.push(s);
        });

        root.innerHTML = `
            <div class="scrub-head">
                <span class="scrub-badge">逐帧审视</span>
                <select id="scrubSelect" aria-label="选择动画场景">
                    ${groups.map((g) => `<optgroup label="${g.name}">${g.items.map((s) => `<option value="${s.id}">${s.label}</option>`).join("")}</optgroup>`).join("")}
                </select>
                <button class="scrub-btn" id="scrubRestart" title="回到 0%">↺</button>
                <button class="scrub-btn" id="scrubPrev" title="后退 1%">−1%</button>
                <button class="scrub-btn" id="scrubNext" title="前进 1%">+1%</button>
                <button class="scrub-btn play" id="scrubPlay" title="播放 / 暂停">▶</button>
            </div>
            <div class="scrub-body">
                <input type="range" id="scrubRange" min="0" max="1000" step="1" value="0" aria-label="动画进度">
                <span class="scrub-pct" id="scrubPct">0.0%</span>
            </div>
        `;

        const sel = document.getElementById("scrubSelect");
        const range = document.getElementById("scrubRange");
        const pct = document.getElementById("scrubPct");
        const playBtn = document.getElementById("scrubPlay");

        animator.onScenarioProgress((st) => {
            if (st.id && sel.value !== st.id) sel.value = st.id;
            const v = Math.round(st.p * 1000);
            range.value = String(v);
            pct.textContent = (st.p * 100).toFixed(1) + "%";
            playBtn.textContent = st.playing ? "❚❚" : "▶";
            playBtn.classList.toggle("playing", st.playing);
        });

        sel.addEventListener("change", () => {
            const p = Number(range.value) / 1000;
            animator.seekScenario(sel.value, p);
        });
        range.addEventListener("input", () => {
            animator.seekScenario(sel.value, Number(range.value) / 1000);
        });
        document.getElementById("scrubRestart").addEventListener("click", () => animator.seekScenario(sel.value, 0));
        document.getElementById("scrubPrev").addEventListener("click", () => animator.stepScenario(-0.01));
        document.getElementById("scrubNext").addEventListener("click", () => animator.stepScenario(0.01));
        playBtn.addEventListener("click", () => animator.toggleScenarioPlay());

        // 初始化在默认场景第 0 帧（像素等同初始桌面图标，不会自动播放）
        animator.seekScenario("open_icon", 0);

        TD.demoCtl = {
            list: () => animator.scenarios,
            seek: (id, p) => animator.seekScenario(id, p),
            play: (id, p = null) => animator.playScenario(id || "open_icon", p),
            pause: () => animator.pauseScenario(),
            toggle: () => animator.toggleScenarioPlay(),
            step: (dp) => animator.stepScenario(dp),
            state: () => animator.getScenarioState(),
        };
        return TD.demoCtl;
    };
})();
