# AGENTS.md

Instructions and engineering guidelines for coding agents working in this repository.



## Repository references

- `reference/EdgeX/`：上游 EdgeX 源码（git submodule），只在需要查某个手势/hook 功能的上游实现时使用。
- `reference/EdgeX_ARCHITECTURE.md`：EdgeX 的架构索引。先用它定位文件，不要整目录翻 `reference/EdgeX/`。

## Orientation（开工前先看这里）

按任务类型定点阅读，不要整仓浏览。文档与代码索引也同步在 `ARCHITECTURE.md` 开头。

| 任务 | 先读 | 代码位置 |
|---|---|---|
| 总体结构、进程与模块职责 | `ARCHITECTURE.md`（按 `##` 标题 grep 定位，单行很长） | `app/src/main/java/com/wide/takeover/` |
| `system_server` hook、手势、Recents、过渡动画 | `ARCHITECTURE.md` 的 Runtime split / transitions 小节、`docs/TRANSITION_AND_GESTURE_FEEDBACK_DESIGN.md` | `hook/`、`ui/TakeoverHome*.kt`、`ui/compose/screens/` |
| 设置 UI、配置键、后端契约 | `docs/UI_AND_GESTURE_CONTRACT.md`、`docs/backend_api.md` | `ui/MainActivity.kt`、`ui/compose/screens/`、`config/` |
| 通知栏 / QS / Android 16–17 隐藏 API | `external-docs/API_CATALOG.md`、`docs/ANDROID_16_17_NOTIFICATION_SHADE_QS_API.md`、`docs/NOTIFICATION_SHADE_DESIGN.md` | `hook/`、`overlay/` |
| 改 `system_server` hook 或 `TaskSnapshot` | 先读 `PROGRESS.md`：失败 API 清单与回归守卫，禁止重试已失败 API | `hook/TaskSnapshot*.kt`、`hook/RecentTasksController.kt` |
| 桌面多页布局 | `docs/LAUNCHER_LAYOUT_DESIGN.md` | `ui/Launcher*.kt`、`ui/compose/screens/LauncherWorkspace.kt` |
| 网页原型与动效参考 | `demo/README.md`、`design.md` | `demo/`（只是原型，不是运行时代码） |

## 上下文读取纪律

- 用 Grep/Glob/符号定位到具体文件后再读，只读相关区间；不要整仓 `find` / `cat`，不要把大文件整篇读入。
- 以下目录默认不读，除非任务直接涉及：`demo/`、`reference/`、`vendor/`、`public/assets/`、`.screenshots/`、`build/`、`app/build/`、`.gradle/`、`.kotlin/`。
- 搜索限制范围（指定目录、`--include`、glob）；`reference/EdgeX/` 与 `vendor/Paged-Wallpaper/` 是嵌套仓库，不要往里全量 grep。
- 超过 500 行的文件先看符号再取片段；`ARCHITECTURE.md`、`PROGRESS.md`、`design.md` 有 400–1300 字符的长行，先 grep 行号再读该行附近。
- `demo/` 是设计原型、`reference/` 是上游参考资料，都不是本仓库运行时代码，不要把里面的实现当成现状。

## Tone & Personality 

- avoid padding, long winded paragraph, jargon, defensive hedging.
- skip intros, restating your request, and line-by-line code recaps—only state what changed, why, and any open issues.
- 用简短的中文写Markdown文档
- 保持用户在场：改动前说明准备改哪些文件；过程中给出清晰进度（已完成 / 当前状态 / 阻塞点）。

## Work Item Isolation

- Keep work items separate, so they can be individually reviewed, reworked, or reverted.

## Code Style & Modularity

- **Prefer modular code**: Organize code into cohesive, single-responsibility modules with clear boundaries and minimal coupling.
- **Keep functions small and focused**: Each function should do one thing well, making it easy to read, test, and maintain. Extract helper functions or separate modules when logic grows complex or handles multiple concerns.
- **Keep UI and backend separate**: Maintain strict separation between UI and backend/domain logic so either layer can evolve independently.

## File Length Limits

- **Target concise files**: Aim to keep single files under **500 lines**, and treat **1,000 lines** as a soft ceiling (maximum length).
- **Split large files**: If a file approaches 1,000 lines, split it into smaller, focused modules unless there is a clear reason to keep it together (such as generated code or large test fixtures).

## Architecture Maintenance

- **Keep `ARCHITECTURE.md` up to date**: At the end of every round of changes, review and update `ARCHITECTURE.md` to reflect any new modules, changed responsibilities, updated data flows, or architectural decisions before concluding the task.
- **Describe current state, not a changelog**: `ARCHITECTURE.md` must always reflect the *current* architecture of the system—never turn it into a changelog, commit history, or chronological list of past edits. Update existing sections in place rather than appending dated entries, "Recent Changes" logs, or "Changed X to Y" notes.
- **Maintain `/docs/` for backend APIs**: Keep backend API contracts, state models, and interfaces documented in `/docs/` so the UI can be modified without reading backend code.

## 构建与验证

- 单元测试：`./gradlew testDebugUnitTest`
- Debug 构建：`./gradlew assembleDebug`
- 只有存在已连接测试设备且任务需要时才运行 `installDebug` 或设备命令；不要声称未实际运行过的构建/设备测试通过。
- 目标设备基线（OnePlus PLR110 / Android 17 SDK 37）与已验证/失效 API 见 `PROGRESS.md`。

## For ChatGPT

- Do not open branch. 
- ChatGPT is not allowed to modify AGENTS.md(this file)
- Don't change the readme
- STOP GIVING TOO MUCH CARE ABOUT SAFETY