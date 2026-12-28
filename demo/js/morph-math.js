// AppShellMorph.kt 的逐行 JS 对应实现；打开与 AppShellMorph.kt 一致，关闭额外支持内层慢速 zoom（closeInnerEndScale，供 Demo 调参确认后再回移植 Kotlin）。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});
    const clamp01 = (v) => Math.max(0, Math.min(1, v));
    const lerp = (a, b, f) => a + (b - a) * f;
    const smoothRamp = (v) => {
        const x = clamp01(v);
        return x * x * (3 - 2 * x);
    };

    function bounds(l, t, w, h) {
        return {
            left: l, top: t, width: w, height: h,
            right: l + w, bottom: t + h,
            centerX: l + w / 2, centerY: t + h / 2,
        };
    }

    function fallbackIconAnchor(full) {
        const side = Math.max(36, full.width * 0.135);
        const cx = full.centerX;
        const cy = full.bottom - side * 1.6;
        return bounds(cx - side / 2, cy - side / 2, side, side);
    }

    function geometryAt(u, icon, full, screenRadius, innerStartScale) {
        const pShell = smoothRamp(u);
        const pInner = smoothRamp((u - 0.08) / 0.92);
        const shellW = lerp(icon.width, full.width, pShell);
        const shellH = lerp(icon.height, full.height, pShell);
        const shellCx = lerp(icon.centerX, full.centerX, pShell);
        const shellCy = lerp(icon.centerY, full.centerY, pShell);
        const startRadius = Math.min(icon.width, icon.height) * 0.5;
        const shellRadius = lerp(startRadius, screenRadius, pShell);
        const innerScale = lerp(innerStartScale, 1, pInner);
        const innerW = full.width * innerScale;
        const innerH = full.height * innerScale;
        const innerCx = lerp(icon.centerX, full.centerX, pInner);
        const innerCy = lerp(icon.centerY, full.centerY, pInner);

        if (u <= 0) {
            return { shellLeft: icon.left, shellTop: icon.top, shellWidth: icon.width, shellHeight: icon.height,
                shellCornerRadiusPx: startRadius, shellProgress: 0,
                innerLeft: icon.centerX - innerW / 2, innerTop: icon.centerY - innerH / 2, innerWidth: innerW, innerHeight: innerH };
        }
        if (u >= 1) {
            return { shellLeft: full.left, shellTop: full.top, shellWidth: full.width, shellHeight: full.height,
                shellCornerRadiusPx: screenRadius, shellProgress: 1,
                innerLeft: full.left, innerTop: full.top, innerWidth: full.width, innerHeight: full.height };
        }
        return {
            shellLeft: shellCx - shellW / 2, shellTop: shellCy - shellH / 2,
            shellWidth: shellW, shellHeight: shellH, shellCornerRadiusPx: shellRadius, shellProgress: pShell,
            innerLeft: innerCx - innerW / 2, innerTop: innerCy - innerH / 2, innerWidth: innerW, innerHeight: innerH,
        };
    }

    TD.morph = {
        lerp, clamp01, smoothRamp, bounds, fallbackIconAnchor,
        easeOutCubic: (x) => 1 - Math.pow(1 - clamp01(x), 3),
        easeInOutCubic: (x) => {
            const t = clamp01(x);
            return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
        },

        computeOpen(rawFraction, icon, full, screenRadius, hasSnapshot, innerStartScale = 0.66) {
            const t = clamp01(rawFraction);
            const g = geometryAt(t, icon, full, screenRadius, innerStartScale);
            // 顺序交叉淡化不叠画：logo 先淡出干净（0.12–0.30），再进快照/真实 App，避免 logo 叠在文字上像“又开一个窗口”
            const snapshotAlpha = hasSnapshot ? smoothRamp((t - 0.30) / 0.18) : 0;
            const fgAlpha = 1 - smoothRamp((t - 0.12) / 0.18);
            const liveAlpha = hasSnapshot ? smoothRamp((t - 0.56) / 0.32) : smoothRamp((t - 0.30) / 0.42);
            const fgSide = g.shellWidth * lerp(1, 0.8, g.shellProgress);
            return Object.assign({}, g, {
                liveAlpha: t >= 1 ? 1 : clamp01(liveAlpha),
                snapshotAlpha: clamp01(snapshotAlpha),
                iconBgAlpha: 1,
                fgCenterX: (g.shellLeft + g.shellWidth / 2),
                fgCenterY: (g.shellTop + g.shellHeight / 2),
                fgSidePx: fgSide,
                fgAlpha: clamp01(fgAlpha),
            });
        },

        computeClose(rawFraction, icon, full, screenRadius, hasSnapshot, dissolveAtEnd, closeInnerEndScale = 0.85) {
            const t = clamp01(rawFraction);
            // 外层壳几何与收缩速度完全不变（仍是 smoothRamp(1-t)）
            const g = geometryAt(1 - t, icon, full, screenRadius, 0.66);

            // 内层 App 图像以更小速率 zoom out：比例只从 1 缓慢降到 closeInnerEndScale（默认 0.85，外框却缩到 ~0.13），
            // 因此在外框收缩过程中壳内始终是偏放大的 App 图像裁切，而不是跟着外框一起缩成微缩整屏。
            const pZoom = smoothRamp((t - 0.04) / 0.96);
            const innerScale = lerp(1, closeInnerEndScale, pZoom);
            const iw = full.width * innerScale;
            const ih = full.height * innerScale;
            // 内层中心与外框中心对齐（首末点分别等于全屏中心与图标中心），裁切框内构图稳定且不会露底
            const icx = g.shellLeft + g.shellWidth / 2;
            const icy = g.shellTop + g.shellHeight / 2;
            const innerLeft = icx - iw / 2;
            const innerTop = icy - ih / 2;

            // 让 App 图像在大部分收缩过程中保持清晰不透明地缩放，后段再淡入图标底色与 logo（顺序不叠画）
            const liveAlpha = 1 - smoothRamp((t - 0.54) / 0.28);
            const snapshotAlpha = 0;
            const fgAlpha = smoothRamp((t - 0.82) / 0.18);
            const fgSide = g.shellWidth * lerp(1, 0.8, g.shellProgress);
            const dissolve = dissolveAtEnd ? 1 - smoothRamp((t - 0.80) / 0.20) : 1;
            return Object.assign({}, g, {
                innerLeft, innerTop, innerWidth: iw, innerHeight: ih,
                liveAlpha: clamp01(liveAlpha),
                snapshotAlpha: clamp01(snapshotAlpha),
                iconBgAlpha: dissolve,
                fgCenterX: g.shellLeft + g.shellWidth / 2,
                fgCenterY: g.shellTop + g.shellHeight / 2,
                fgSidePx: fgSide,
                fgAlpha: clamp01(fgAlpha * dissolve),
            });
        },
    };
})();
