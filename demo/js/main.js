// 入口装配：连接 store、手机场景、动画引擎、手势与设置面板，并绑定演示触发按钮。
(function () {
    const TD = window.TakeoverDemo;
    const store = TD.createStore();
    const scene = TD.createPhoneScene(store);
    const animator = TD.createAnimator(scene, store);
    TD.animator = animator;
    TD.scene = scene;
    TD.store = store;
    window.TD = TD; // 便于控制台调试与自动化验证

    TD.attachGestures(scene, store, animator);
    const panel = TD.renderSettingsPanel(store, scene, animator);
    const scrubCtl = TD.createScrubPanel(animator);
    TD.demoCtl = scrubCtl;

    store.subscribe(() => scene.applyPrefsToScene());

    const triggers = [
        { label: "① 开「设置」", run: () => animator.openFromIcon("settings") },
        { label: "② 短上滑→桌面", run: () => animator.closeToHome() },
        { label: "③ 绿箭长滑→网格", run: () => animator.simulateArrowSwipe() },
        { label: "④ 最近任务进出", run: () => scene.state.mode === "recents" ? animator.closeRecentsToHome() : animator.openRecents() },
        {
            label: "⑤ 离屏图标关回",
            run: async () => {
                if (scene.state.mode !== "home" || scene.state.homePage !== 1) {
                    scene.showHome();
                    scene.setHomePageImmediate(1);
                }
                // 地图图标在第 1 页，当前停在第 2 页：打开后关闭即演示图标不在屏上的 App→Home
                await animator.openFromIcon("maps");
                setTimeout(() => {
                    if (scene.state.currentApp === "maps" && scene.state.mode === "app") animator.closeToHome();
                }, 350);
            },
        },
        { label: "⑥ 边缘长滑达标", run: () => animator.simulateLongSwipe("pass") },
        { label: "⑦ 边缘短滑返回", run: () => animator.simulateLongSwipe("fail") },
        { label: "⑧ 开「Spotify」", run: () => animator.openFromIcon("spotify") },
    ];

    const grid = document.getElementById("triggerGrid");
    triggers.forEach((t) => {
        const b = document.createElement("button");
        b.className = "trigger-btn";
        b.textContent = t.label;
        b.addEventListener("click", t.run);
        grid.appendChild(b);
    });

    document.getElementById("btnExport").addEventListener("click", () => panel.exportContract());
    document.getElementById("btnReset").addEventListener("click", () => {
        store.reset();
        animator.cancelAll();
        scene.setHomePageImmediate(1);
        scene.showHome();
        scene.toast("已恢复默认参数");
    });
    document.getElementById("btnGridPreview").addEventListener("click", () => animator.openRecents());
    document.getElementById("btnSlow").addEventListener("click", (e) => {
        const slow = animator.getSlowFactor() === 1;
        animator.setSlowFactor(slow ? 0.3 : 1);
        e.currentTarget.textContent = slow ? "0.3× 慢动作：开" : "0.3× 慢动作：关";
        e.currentTarget.classList.toggle("primary", slow);
    });

    // 键盘快捷键：1 开设置 / 2 关或回桌面 / 3 箭头进网格 / 4 长滑测试
    window.addEventListener("keydown", (e) => {
        if (e.target && e.target.tagName === "INPUT") return;
        if (e.key === "1") animator.openFromIcon("settings");
        else if (e.key === "2") animator.closeToHome();
        else if (e.key === "3") animator.simulateArrowSwipe();
        else if (e.key === "4") animator.simulateLongSwipe("pass");
    });

    // 根据当前视口剩余空间等比缩放手机，保证宽屏下一屏完整放下
    const bezel = document.getElementById("phoneBezel");
    const fitBox = document.getElementById("phoneFit");
    function fitPhone() {
        const dock = document.getElementById("scrubDock");
        const dockH = dock ? dock.offsetHeight + 14 : 0;
        const stageW = fitBox.parentElement.clientWidth - 16;
        const stageH = fitBox.parentElement.clientHeight - dockH - 14;
        const scale = Math.max(0.28, Math.min(1, stageW / 410, stageH / 878));
        fitBox.style.width = (410 * scale).toFixed(1) + "px";
        fitBox.style.height = (878 * scale).toFixed(1) + "px";
        bezel.style.transform = "scale(" + scale.toFixed(4) + ")";
    }
    fitPhone();
    window.addEventListener("resize", fitPhone);

    scene.toast("点击桌面图标体验无跳变图标壳过渡");
})();
