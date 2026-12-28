// Demo 中的应用元数据与模拟界面内容（用于 live app、snapshot、网格卡片预览）。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    const LIST = [
        { id: "settings", name: "设置", pkg: "com.android.settings", bg: "linear-gradient(145deg,#3B7BFF,#1F5BE0)", screenBg: "#121419" },
        { id: "spotify", name: "Spotify", pkg: "com.spotify.music", bg: "#1DB954", screenBg: "#121915" },
        { id: "camera", name: "相机", pkg: "com.oneplus.camera", bg: "#262B36", screenBg: "#0B0C0E" },
        { id: "photos", name: "相册", pkg: "com.google.photos", bg: "#FFFFFF", screenBg: "#15171D" },
        { id: "chrome", name: "Chrome", pkg: "com.android.chrome", bg: "#FFFFFF", screenBg: "#F5F7FA" },
        { id: "maps", name: "地图", pkg: "com.google.maps", bg: "linear-gradient(145deg,#E8F5E9,#C8E6C9)", screenBg: "#E3E8EE" },
        { id: "clock", name: "时钟", pkg: "com.best.deskclock", bg: "linear-gradient(145deg,#4A5263,#262C38)", screenBg: "#121419" },
        { id: "messages", name: "信息", pkg: "com.android.messaging", bg: "linear-gradient(145deg,#34C759,#1EA846)", screenBg: "#121419" },
        { id: "mail", name: "邮箱", pkg: "com.google.android.gm", bg: "#FFFFFF", screenBg: "#F7F8FA" },
        { id: "music", name: "音乐", pkg: "com.oneplus.music", bg: "linear-gradient(145deg,#FF5C8A,#D83666)", screenBg: "#1A1218" },
        { id: "files", name: "文件", pkg: "com.google.android.files", bg: "linear-gradient(145deg,#4D9DE0,#2A75BC)", screenBg: "#121419" },
        { id: "play", name: "Play 商店", pkg: "com.android.vending", bg: "#FFFFFF", screenBg: "#121419" },
        { id: "calendar", name: "日历", pkg: "com.android.calendar", bg: "#FFFFFF", screenBg: "#F5F7FA" },
        { id: "weather", name: "天气", pkg: "com.oneplus.weather", bg: "linear-gradient(145deg,#4FC3F7,#1976D2)", screenBg: "#122033" },
        { id: "notes", name: "便签", pkg: "com.android.notes", bg: "linear-gradient(145deg,#FFD54F,#FFA000)", screenBg: "#1E1A12" },
        { id: "compass", name: "指南针", pkg: "com.android.compass", bg: "linear-gradient(145deg,#4A5263,#262C38)", screenBg: "#121419" },
    ];

    const DOCK = ["phone", "messages", "chrome", "camera"];

    const SETTINGS_ROWS = [
        ["#34C759", "网络与互联网", "WLAN、SIM、移动数据"],
        ["#34C759", "蓝牙与已连接设备", "OnePlus Buds · 已连接"],
        ["#5A6BFF", "壁纸与样式", "颜色、主题与动态壁纸"],
        ["#FF9F0A", "显示与亮度", "深色模式 · 120Hz"],
        ["#FF453A", "声音与振动", "触感反馈已开启"],
        ["#0A84FF", "应用与通知", "管理权限与后台活动"],
        ["#64D2FF", "电池", "健康度 98% · 智能充电"],
        ["#BF5AF2", "密码、通行密钥与账号", "自动填充与同步"],
        ["#98989D", "系统", "手势 · 语言 · 日期时间"],
        ["#98989D", "关于手机", "OnePlus PLR110 · Android 17"],
    ];

    function rowHtml(accent, title, sub, idx) {
        return `<div class="s-row"><div class="s-dot" style="background:${accent}"></div><div class="s-text"><div class="s-title">${title}</div><div class="s-sub">${sub}</div></div><div class="s-arrow">›</div></div>`;
    }

    function renderScreen(appId, opts = {}) {
        const app = LIST.find((a) => a.id === appId) || LIST[0];
        const sub = opts.subPage ? true : false;
        let body = "";

        if (app.id === "settings") {
            body = `
                <div class="app-hdr dark"><div class="app-hdr-title">设置</div><div class="app-hdr-sub">个性化你的系统体验</div></div>
                <div class="search-pill">⌕ 搜索设置项</div>
                <div class="profile-card"><div class="profile-avatar">M</div><div><div style="font-weight:700;font-size:14px">Master 的设备</div><div style="font-size:11px;color:#9AA3B2">云同步已开启 · 备份正常</div></div></div>
                <div class="s-group">${SETTINGS_ROWS.slice(0, sub ? 5 : 9).map((r, i) => rowHtml(r[0], r[1], r[2], i)).join("")}</div>`;
        } else if (app.id === "spotify") {
            body = `
                <div class="sp-top"><span>‹</span><span class="sp-pill">正在播放 · 每日推荐</span><span>⋯</span></div>
                <div class="sp-art"><div class="sp-art-inner">♪</div></div>
                <div class="sp-title">Midnight Afterglow</div><div class="sp-sub">Luna Waves</div>
                <div class="sp-bar"><div></div></div><div class="sp-time"><span>1:42</span><span>3:36</span></div>
                <div class="sp-controls"><span>⤮</span><span>◀</span><span class="sp-play">❚❚</span><span>▶</span><span>⤳</span></div>`;
        } else if (app.id === "camera") {
            body = `
                <div class="cam-vf"><div class="cam-grid"></div><div class="cam-focus-box"></div>
                    <div class="cam-top-bar">HDR · 1× · 2× · 0.6×</div>
                    <div class="cam-modes"><span>夜景</span><span>照片</span><span>视频</span><span>人像</span></div>
                    <div class="cam-bottom"><div class="cam-thumb"></div><div class="cam-shutter"></div><div class="cam-flip">↻</div></div>
                </div>`;
        } else if (app.id === "photos") {
            const colors = ["#FF6B6B", "#4ECDC4", "#FFE66D", "#A8E6CF", "#FF8B94", "#6C91C2", "#F3A683", "#778BEB", "#B8E994", "#F8C291", "#82CCDD", "#D6A2E8"];
            body = `<div class="app-hdr dark"><div class="app-hdr-title">照片</div><div class="app-hdr-sub">回忆 · 精选照片</div></div><div class="photo-grid">${colors.map((c) => `<div class="photo-tile" style="background:linear-gradient(135deg,${c},#263248)"></div>`).join("")}</div>`;
        } else if (app.id === "chrome") {
            body = `
                <div class="chr-bar"><span>‹</span><div class="chr-url">🔒 android.example/gestures</div><span>⋮</span></div>
                <div class="chr-body"><div class="chr-hero"><div class="chr-tag">SYSTEM UI</div><h3>流畅的窗口形变体验</h3><p>外框与内层按各自节奏连续变化，过渡自然不生硬。</p></div><div class="chr-card"></div><div class="chr-card short"></div><div class="chr-card"></div></div>`;
        } else if (app.id === "maps") {
            body = `<div class="map-canvas"><svg viewBox="0 0 390 858" preserveAspectRatio="none"><path d="M0 260 Q180 210 390 300 M0 520 Q200 480 390 560 M110 0 Q140 400 90 858 M280 0 Q250 450 310 858" stroke="#fff" stroke-width="26" fill="none"/></svg><div class="map-pin">📍</div><div class="map-sheet"><b>附近</b><div class="map-pills"><span>咖啡</span><span>餐厅</span><span>加油站</span></div><div class="chr-card"></div><div class="chr-card short"></div></div></div>`;
        } else if (app.id === "clock") {
            body = `<div class="clock-wrap"><div class="clock-dial"><div class="clock-hand h1"></div><div class="clock-hand h2"></div><div class="clock-center"></div></div><div class="clock-digits">14:30</div><div class="clock-sub">周一，12月27日</div></div>`;
        } else if (app.id === "messages") {
            body = `<div class="app-hdr dark"><div class="app-hdr-title">信息</div><div class="app-hdr-sub">3 个未读会话</div></div><div class="s-group">${SETTINGS_ROWS.slice(0, 7).map((r, i) => rowHtml(r[0], ["妈妈", "快递员", "项目讨论群", "Alex", "银行服务", "同事小周", "验证码"][i], "好，那就这么定了，回头见～", i)).join("")}</div>`;
        } else {
            body = `<div class="app-hdr" style="background:${app.bg};color:#fff"><div class="app-hdr-title">${app.name}</div><div class="app-hdr-sub" style="color:rgba(255,255,255,.8)">${app.pkg}</div></div><div class="s-group">${SETTINGS_ROWS.slice(0, 6).map((r, i) => rowHtml(r[0], `${app.name} 功能 ${i + 1}`, "模拟内容行，用于观察交叉淡化与缩放", i)).join("")}</div>`;
        }

        const isLight = app.screenBg === "#F5F7FA" || app.screenBg === "#F7F8FA" || app.screenBg === "#E3E8EE";
        return `<div class="app-screen ${isLight ? "light-screen" : ""}" style="background:${app.screenBg}">${body}</div>`;
    }

    TD.apps = {
        list: LIST,
        dock: DOCK,
        dockLabels: { phone: "电话" },
        byId: id => LIST.find((a) => a.id === id) || { id, name: id === "phone" ? "电话" : id, pkg: "android", bg: "#2EB85C", screenBg: "#121419" },
        nameOf: id => {
            const found = LIST.find((a) => a.id === id);
            return found ? found.name : ({ phone: "电话" }[id] || id);
        },
        bgOf: id => {
            const found = LIST.find((a) => a.id === id);
            return found ? found.bg : "#2EB85C";
        },
        renderScreen,
    };
})();
