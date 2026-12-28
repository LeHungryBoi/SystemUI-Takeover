// 纯矢量手势墨迹绘制：底部描绘生长箭头 / 二段叠层绿翼，边缘回勾箭头 → X 火花（或退后台双层箭头）。
// 只负责视觉路径与自身收回动画，不执行应用导航或杀进程动作。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    TD.createInkFeedback = function (scene, store, runWithToken) {
        const { el, W, H } = scene;
        const bottomTip = { x: W / 2, y: H - 120 };

        function drawPath(node, d, progress) {
            node.setAttribute("d", d);
            node.style.strokeDasharray = "1";
            node.style.strokeDashoffset = String(1 - TD.morph.clamp01(progress));
        }

        function resetBottom() {
            el.inkBottom.removeAttribute("transform");
            el.inkBottom.style.opacity = "0";
            el.inkBottom.classList.remove("recents");
        }

        function resetSide() {
            el.inkSide.removeAttribute("transform");
            el.inkSide.style.opacity = "0";
        }

        function arrowMaxDrag() {
            const pct = Number(store.get("recents_arrow_trigger_height_percent")) || 20;
            return H * (pct / 100);
        }

        function beginBottom() {
            el.inkBottom.style.opacity = "1";
            updateBottom(0, arrowMaxDrag());
        }

        function updateBottom(dragPx, maxDragPx) {
            const maxDrag = maxDragPx || arrowMaxDrag();
            const p = TD.morph.clamp01(dragPx / maxDrag);
            const reached = dragPx >= maxDrag;
            const baseY = H - 28;
            const tipY = baseY - Math.min(190, 18 + dragPx * 0.86);
            bottomTip.x = W / 2;
            bottomTip.y = tipY;

            el.inkBottom.style.opacity = "1";
            el.inkBottom.classList.toggle("recents", reached);
            const stemD = `M ${W / 2} ${baseY} C ${W / 2} ${baseY - 36}, ${W / 2} ${tipY + 46}, ${W / 2} ${tipY}`;
            drawPath(el.inkBottomStem, stemD, dragPx / 26);
            drawPath(el.inkBottomGlow, stemD, dragPx / 26);

            const tighten = TD.morph.clamp01((p - 0.45) / 0.55);
            const wing = 23 - tighten * 4 + Math.sin(p * Math.PI) * 3;
            const wingDrop = 21 - tighten * 7;
            const headD = `M ${W / 2 - wing} ${tipY + wingDrop} Q ${W / 2 - wing * 0.42} ${tipY + wingDrop * 0.25} ${W / 2} ${tipY} Q ${W / 2 + wing * 0.42} ${tipY + wingDrop * 0.25} ${W / 2 + wing} ${tipY + wingDrop}`;
            el.inkBottomHead.setAttribute("d", headD);
            el.inkBottomHead.style.opacity = String(TD.morph.clamp01((dragPx - 6) / 16));

            const chevD = (cy, half) => `M ${W / 2 - half} ${cy + 10} Q ${W / 2 - half * 0.4} ${cy + 2} ${W / 2} ${cy - 5} Q ${W / 2 + half * 0.4} ${cy + 2} ${W / 2 + half} ${cy + 10}`;
            el.inkBottomChev1.setAttribute("d", chevD(tipY - 34, 24));
            el.inkBottomChev2.setAttribute("d", chevD(tipY - 66, 19));
            return reached;
        }

        async function cancelBottom(my) {
            if (el.inkBottom.style.opacity === "0") return;
            await runWithToken(my, 160, (p) => {
                const e = TD.morph.easeOutCubic(p);
                el.inkBottom.setAttribute("transform", `translate(0 ${e * 28})`);
                el.inkBottom.style.opacity = String(1 - e);
            });
            resetBottom();
        }

        // 边缘横拉 HUD：未达阈值回勾箭头；过阈值按配置变 X 火花或双层下沉箭头
        function updateSide(side, swipePx, anchorY) {
            const pct = (swipePx / W) * 100;
            const threshold = Number(store.get("long_swipe_back_threshold_percent")) || 80;
            const reached = pct >= threshold;
            const action = store.get("long_swipe_back_action");
            const killReached = reached && action !== "background";

            el.inkSide.style.opacity = "1";
            el.inkSide.classList.toggle("reached", killReached);
            el.inkSide.classList.toggle("bg-mode", reached && action === "background");

            const dir = side === "left" ? 1 : -1;
            const ox = side === "left" ? 2 : W - 2;
            const y = anchorY || H * 0.46;
            const ex = ox + dir * Math.min(225, swipePx * 0.82);
            const stemD = `M ${ox} ${y} C ${ox + dir * 30} ${y - 12}, ${ex - dir * 42} ${y + 10}, ${ex} ${y}`;
            drawPath(el.inkSideStem, stemD, swipePx / 22);
            drawPath(el.inkSideGlow, stemD, swipePx / 22);

            el.inkSideHead.style.opacity = "1";
            el.inkSideExtra.style.opacity = "0";
            if (!reached) {
                const tipX = ex - dir * 18;
                const wingX = ex + dir * 3;
                el.inkSideHead.setAttribute("d", `M ${wingX} ${y - 16} L ${tipX} ${y} L ${wingX} ${y + 16}`);
                el.inkSideHead.style.strokeDasharray = "none";
            } else if (killReached) {
                const cx = ex - dir * 4, r = 16;
                el.inkSideHead.setAttribute("d", `M ${cx - r} ${y - r} L ${cx + r} ${y + r} M ${cx - r} ${y + r} L ${cx + r} ${y - r}`);
                el.inkSideHead.style.strokeDasharray = "none";
                el.inkSideStem.style.opacity = "0.42";
                const bloom = TD.morph.clamp01((pct - threshold) / 14);
                const inner = 22 + bloom * 4, outer = 30 + bloom * 16;
                el.sideSparks.forEach((line, i) => {
                    const a = (Math.PI * 2 * i) / el.sideSparks.length + Math.PI / 8;
                    line.setAttribute("d", `M ${cx + Math.cos(a) * inner} ${y + Math.sin(a) * inner} L ${cx + Math.cos(a) * outer} ${y + Math.sin(a) * outer}`);
                    line.style.opacity = String(reached ? 0.65 + bloom * 0.35 : 0);
                    line.style.strokeDasharray = "none";
                });
            } else {
                el.inkSideExtra.style.opacity = "1";
                el.inkSideHead.setAttribute("d", `M ${ex - dir * 18} ${y - 14} L ${ex} ${y + 8} L ${ex + dir * 18} ${y - 14}`);
                el.inkSideExtra.setAttribute("d", `M ${ex - dir * 12} ${y - 26} L ${ex + dir * 4} ${y - 10} L ${ex + dir * 20} ${y - 26}`);
                el.inkSideHead.style.strokeDasharray = "none";
                el.inkSideExtra.style.strokeDasharray = "none";
            }
            if (!killReached) el.sideSparks.forEach((line) => { line.style.opacity = "0"; });
            el.inkSideStem.style.opacity = reached && killReached ? "0.42" : "1";
            return { pct, reached, side };
        }

        async function hideSide(my, animate = true) {
            if (!animate || el.inkSide.style.opacity === "0") { resetSide(); return; }
            await runWithToken(my, 140, (p) => { el.inkSide.style.opacity = String(1 - TD.morph.easeOutCubic(p)); });
            resetSide();
        }

        return {
            bottomTip, arrowMaxDrag, beginBottom, updateBottom, cancelBottom, resetBottom,
            updateSide, resetSide, hideSide,
        };
    };
})();
