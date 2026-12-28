// 右侧设置面板：完全由 config-schema.js 驱动渲染，控件变更直接写 store 并实时驱动手机动画。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    function esc(s) {
        return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
    }

    function formatSlider(item, v) {
        if (item.percent) return Math.round(Number(v) * 100) + "%";
        return Number(v) + (item.unit || "");
    }

    function buildContractPayload(store) {
        return {
            name: "Takeover UI & Gesture Config Contract",
            prefsFile: "config",
            storageFormat: "string (ConfigStore.putConfig 全部以 String 写入 SharedPreferences)",
            generatedAt: new Date().toISOString(),
            sections: TD.sections,
            schema: TD.settingsSchema.map((s) => ({
                id: s.id, key: s.key, section: s.section, title: s.title, desc: s.desc,
                type: s.type, default: s.default, min: s.min, max: s.max, step: s.step,
                unit: s.unit, percent: s.percent, options: s.options, backend: s.backend,
                hasVisibleWhen: typeof s.visibleWhen === "function",
            })),
            currentValues: store.all(),
            androidSharedPreferencesStrings: TD.toAndroidStringMap(store.all()),
        };
    }

    function downloadJson(filename, data) {
        const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json;charset=utf-8" });
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url;
        a.download = filename;
        document.body.appendChild(a);
        a.click();
        setTimeout(() => { URL.revokeObjectURL(url); a.remove(); }, 200);
    }

    function copyText(text) {
        if (navigator.clipboard && navigator.clipboard.writeText) {
            return navigator.clipboard.writeText(text).catch(() => fallbackCopy(text));
        }
        return Promise.resolve(fallbackCopy(text));
    }

    function fallbackCopy(text) {
        const ta = document.createElement("textarea");
        ta.value = text;
        document.body.appendChild(ta);
        ta.select();
        try { document.execCommand("copy"); } catch (_) {}
        ta.remove();
    }

    TD.renderSettingsPanel = function (store, scene, animator) {
        const rootEl = document.getElementById("settingsRoot");
        let activeSection = "transition";
        let lastVisSig = "";

        function visSignature(s) {
            return TD.settingsSchema.filter((i) => i.section === activeSection)
                .map((i) => (!i.visibleWhen || i.visibleWhen(s)) ? "1" : "0").join("");
        }

        function cardHtml(item, state) {
            const badge = item.backend === "implemented"
                ? `<span class="backend-pill impl">已接入后端</span>`
                : `<span class="backend-pill contract">Demo 契约·待接入</span>`;
            const head = `<div class="setting-title-row"><span class="setting-title">${esc(item.title)}</span>${badge}</div>`;
            const desc = `<div class="setting-desc">${esc(item.desc)}</div>`;
            const keyTag = `<div class="key-tag">config.${esc(item.key)}</div>`;
            const val = state[item.key];

            if (item.type === "switch") {
                return `<div class="setting-card switch-card" data-item-id="${item.id}">
                    <div>${head}${desc}${keyTag}</div>
                    <button class="switch ${val ? "on" : ""}" data-switch-key="${item.key}" aria-label="${esc(item.title)}"></button>
                </div>`;
            }
            if (item.type === "slider") {
                return `<div class="setting-card" data-item-id="${item.id}">
                    <div class="slider-head"><span class="setting-title">${esc(item.title)}</span><span class="slider-val" data-slider-label="${item.key}">${formatSlider(item, val)}</span></div>
                    ${desc}
                    <input type="range" min="${item.min}" max="${item.max}" step="${item.step}" value="${val}" data-slider-key="${item.key}">
                    <div style="display:flex;justify-content:space-between;font-size:10.5px;color:var(--text-muted)"><span>${formatSlider(item, item.min)}</span><span>默认 ${formatSlider(item, item.default)}</span><span>${formatSlider(item, item.max)}</span></div>
                    ${keyTag}
                </div>`;
            }
            if (item.type === "choice") {
                return `<div class="setting-card" data-item-id="${item.id}">
                    ${head}${desc}
                    <div class="choice-row">${item.options.map((o) => `<button class="choice-btn ${String(o.value) === String(val) ? "active" : ""}" data-choice-key="${item.key}" data-choice-val="${esc(o.value)}">${esc(o.label)}</button>`).join("")}</div>
                    ${keyTag}
                </div>`;
            }
            return "";
        }

        function overviewHtml() {
            const on = store.get("app_transition_scale_rotate_enabled");
            return `
                <div class="status-grid">
                    <div class="status-box"><div class="k">App 图标壳过渡</div><div class="v ${on ? "ok" : ""}">${on ? "已启用 · Default" : "已关闭"}</div></div>
                    <div class="status-box"><div class="k">边缘长滑阈值</div><div class="v">${store.get("long_swipe_back_threshold_percent")}%（${store.get("long_swipe_back_action") === "kill" ? "杀应用" : "退后台"}）</div></div>
                    <div class="status-box"><div class="k">两段上滑墨迹箭头</div><div class="v">${store.get("recents_arrow_feedback_enabled") ? "开启" : "关闭"}</div></div>
                    <div class="status-box"><div class="k">LSPosed 作用域</div><div class="v ok">android (系统框架)</div></div>
                </div>
                <div class="section-heading"><h3>交互能力预览</h3><p>点击卡片切换到对应设置分组，或直接触发左侧手机演示</p></div>
                <div class="link-cards">
                    <div class="link-row" data-nav="transition"><div><b>应用过渡设置</b><span>外层圆角壳、内层 66% 起始慢扩、图标→快照→App 交叉淡化</span></div><span>›</span></div>
                    <div class="link-row" data-nav="gestures"><div><b>手势与边缘长滑</b><span>底部短上滑回桌面 / 二段进最近任务；边缘内指 Back 箭头→X 变形墨迹</span></div><span>›</span></div>
                    <div class="link-row" data-nav="recents"><div><b>网格最近任务</b><span>沿用双列网格视图，窗口按形状缩进对应卡片</span></div><span>›</span></div>
                    <div class="link-row" data-act="demo-recents"><div><b>立即播放：进出最近任务空间连续动画</b><span>桌面退后 ↔ 卡片推进浮现，互为反序无硬切</span></div><span>▶</span></div>
                    <div class="link-row" data-act="demo-long"><div><b>立即播放：当前阈值的长滑动作</b><span>演示从屏幕边缘长滑达到阈值后的动作</span></div><span>▶</span></div>
                </div>`;
        }

        function systemExtraHtml() {
            return `
                <div class="section-heading" style="margin-top:16px"><h3>模块与快照维护</h3><p>与手机真实安装约定一致</p></div>
                <div class="link-cards">
                    <div class="link-row" data-act="export-json"><div><b>导出配置契约 JSON</b><span>下载包含 schema、默认值、当前值及 Android String Map 的完整契约文件</span></div><span>⬇</span></div>
                    <div class="link-row" data-act="copy-prefs"><div><b>复制 Android SharedPreferences 键值</b><span>复制可写入 SharedPreferences("config") 的字符串 Map JSON（已过滤纯 Demo 参数）</span></div><span>⧉</span></div>
                    <div class="link-row" data-act="reset-default"><div><b>恢复全部默认参数</b><span>清空本地保存的调参结果，回到 380ms / 66% / 80% / 杀应用</span></div><span>↺</span></div>
                </div>
                <div class="setting-desc" style="margin:12px 4px 0">说明：黄色「Demo 契约·待接入」标签表示该项目前只在网页 Demo 中生效（长滑阈值/动作、箭头手势反馈等），Android 后端 Hook 尚未读取。Android 设置页会标明或直接隐藏未接入后端的项目，绝不放假开关。</div>`;
        }

        function renderBody() {
            const state = store.all();
            const secMeta = TD.sections.find((s) => s.id === activeSection);
            const heading = `<div class="section-heading"><h3>${esc(secMeta.title)}</h3><p>${esc(secMeta.subtitle)}</p></div>`;
            const items = TD.settingsSchema.filter((i) => i.section === activeSection)
                .filter((i) => !i.visibleWhen || i.visibleWhen(state));

            let body = "";
            if (activeSection === "overview") body = overviewHtml();
            else body = items.map((i) => cardHtml(i, state)).join("") + (activeSection === "system" ? systemExtraHtml() : "");

            rootEl.querySelector("#schemaBody").innerHTML = heading + body;
            rootEl.querySelectorAll(".seg-tab").forEach((t) => t.classList.toggle("active", t.dataset.section === activeSection));
            lastVisSig = visSignature(state);
            renderCfgPreview();
        }

        function syncInPlace() {
            const state = store.all();
            const sig = visSignature(state);
            if (sig !== lastVisSig) { renderBody(); return; }
            rootEl.querySelectorAll("[data-switch-key]").forEach((b) => b.classList.toggle("on", !!state[b.dataset.switchKey]));
            rootEl.querySelectorAll("[data-choice-key]").forEach((b) => b.classList.toggle("active", String(b.dataset.choiceVal) === String(state[b.dataset.choiceKey])));
            rootEl.querySelectorAll("[data-slider-key]").forEach((inp) => {
                const k = inp.dataset.sliderKey;
                inp.value = state[k];
                const item = TD.settingsSchema.find((i) => i.key === k);
                const lbl = rootEl.querySelector(`[data-slider-label="${k}"]`);
                if (item && lbl) lbl.textContent = formatSlider(item, state[k]);
            });
            renderCfgPreview();
        }

        function renderCfgPreview() {
            const pre = document.getElementById("cfgPreviewPre");
            if (pre) pre.textContent = JSON.stringify(TD.toAndroidStringMap(store.all()), null, 2);
        }

        rootEl.innerHTML = `
            <div class="settings-shell">
                <div class="settings-header">
                    <h2>Takeover</h2>
                    <p>系统界面接管设置 · 全新自有界面（非 EdgeX UI）· 所有改动实时驱动中间手机预览</p>
                </div>
                <div class="seg-tabs">
                    ${TD.sections.map((s) => `<button class="seg-tab ${s.id === activeSection ? "active" : ""}" data-section="${s.id}">${esc(s.title)}</button>`).join("")}
                </div>
                <div id="schemaBody"></div>
                <details class="cfg-preview">
                    <summary>查看当前 Android SharedPreferences("config") 字符串键值（仅真实后端键）</summary>
                    <pre id="cfgPreviewPre"></pre>
                </details>
            </div>
        `;

        rootEl.addEventListener("click", (e) => {
            const tab = e.target.closest(".seg-tab");
            if (tab) { activeSection = tab.dataset.section; renderBody(); return; }

            const sw = e.target.closest("[data-switch-key]");
            if (sw) { const k = sw.dataset.switchKey; store.set(k, !store.get(k)); return; }

            const ch = e.target.closest("[data-choice-key]");
            if (ch) { store.set(ch.dataset.choiceKey, ch.dataset.choiceVal); return; }

            const nav = e.target.closest("[data-nav]");
            if (nav) { activeSection = nav.dataset.nav; renderBody(); return; }

            const actEl = e.target.closest("[data-act]");
            if (!actEl) return;
            const act = actEl.dataset.act;
            if (act === "demo-recents") {
                if (scene.state.mode === "recents") animator.closeRecentsToHome();
                else animator.openRecents();
            }
            else if (act === "demo-long") animator.simulateLongSwipe("pass");
            else if (act === "export-json") {
                downloadJson("takeover-ui-config-contract.json", buildContractPayload(store));
                scene.toast("已导出配置契约 JSON");
            } else if (act === "copy-prefs") {
                copyText(JSON.stringify(TD.toAndroidStringMap(store.all()), null, 2)).then(() => scene.toast("已复制 SharedPreferences 键值 JSON"));
            } else if (act === "reset-default") {
                store.reset();
                scene.toast("已恢复全部默认参数");
            }
        });

        rootEl.addEventListener("input", (e) => {
            const inp = e.target.closest("[data-slider-key]");
            if (inp) store.set(inp.dataset.sliderKey, parseFloat(inp.value));
        });

        store.subscribe(syncInPlace);
        renderBody();

        return {
            exportContract: () => downloadJson("takeover-ui-config-contract.json", buildContractPayload(store)),
            copyPrefs: () => copyText(JSON.stringify(TD.toAndroidStringMap(store.all()), null, 2)),
            resetDefaults: () => store.reset(),
            selectSection: (id) => { activeSection = id; renderBody(); },
        };
    };
})();
