// 响应式配置状态：持久化到 localStorage，改动即时通知手机预览和设置面板。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});
    const STORAGE_KEY = "takeover_ui_demo_state_v1";

    TD.createStore = function () {
        const listeners = new Set();
        let state = TD.defaultValues();

        try {
            const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "null");
            if (saved && typeof saved === "object") {
                Object.keys(state).forEach((k) => {
                    if (k in saved) state[k] = saved[k];
                });
            }
        } catch (_) {}
        // 过渡风格暂时只开放 Default，清掉本地缓存的旧风格选择
        state.app_transition_style = "default";

        function persist() {
            try { localStorage.setItem(STORAGE_KEY, JSON.stringify(state)); } catch (_) {}
        }

        function emit() {
            persist();
            listeners.forEach((fn) => fn(state));
        }

        return {
            get(key) { return state[key]; },
            all() { return Object.assign({}, state); },
            set(key, value) {
                if (key === "app_transition_style") value = "default";
                if (state[key] === value) return;
                state[key] = value;
                emit();
            },
            reset() {
                state = TD.defaultValues();
                emit();
            },
            subscribe(fn) {
                listeners.add(fn);
                return () => listeners.delete(fn);
            },
        };
    };
})();
