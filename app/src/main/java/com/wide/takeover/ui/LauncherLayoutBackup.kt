package com.wide.takeover.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class LauncherFolderEntry(
    val id: String,
    val label: String,
    val apps: List<LaunchableAppEntry>,
)

data class LauncherWorkspaceItem(
    val id: String,
    val app: LaunchableAppEntry? = null,
    val folder: LauncherFolderEntry? = null,
    val isSpacer: Boolean = false,
)

data class LauncherLayoutSnapshot(
    val pageCount: Int,
    val homePageIndex: Int,
    val pages: List<List<LauncherWorkspaceItem>>,
    val columns: Int = 6,
    val dockItems: List<LauncherWorkspaceItem> = emptyList(),
)

data class LauncherLayoutRestoreResult(
    val layout: LauncherLayoutSnapshot,
    val missingApps: List<String>,
)

object LauncherLayoutBackup {
    const val SCHEMA_VERSION = 1
    const val DEFAULT_COLUMNS = 6
    const val MIN_COLUMNS = 3
    const val MAX_COLUMNS = 6
    private const val PREF_KEY = "launcher_layout_backup_json"

    fun encode(layout: LauncherLayoutSnapshot): String = JSONObject().apply {
        put("schemaVersion", SCHEMA_VERSION)
        put("pageCount", layout.pages.size.coerceIn(1, 7))
        put("columns", layout.columns.coerceIn(MIN_COLUMNS, MAX_COLUMNS))
        put("homePageIndex", layout.homePageIndex.coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0)))
        put("pages", JSONArray().apply {
            layout.pages.forEach { page ->
                put(JSONArray().apply { page.forEach { put(encodeItem(it)) } })
            }
        })
        put("dock", JSONArray().apply { layout.dockItems.forEach { put(encodeItem(it)) } })
    }.toString(2)

    fun decode(
        raw: String,
        installedApps: List<LaunchableAppEntry>,
        targetPageCount: Int? = null,
    ): LauncherLayoutRestoreResult {
        val root = JSONObject(raw)
        require(root.optInt("schemaVersion", SCHEMA_VERSION) == SCHEMA_VERSION) {
            "Unsupported launcher backup version"
        }
        val byPackage = installedApps.associateBy { it.packageName }
        val byLabel = installedApps.groupBy { it.label.trim().lowercase(Locale.ROOT) }
        val missing = linkedSetOf<String>()

        fun resolveApp(value: JSONObject): LaunchableAppEntry? {
            val packageName = value.optString("packageName").takeIf { it.isNotBlank() }
            val label = value.optString("label").trim()
            val aliases = value.optJSONArray("aliases")?.let { array ->
                (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty()
            val resolved = packageName?.let(byPackage::get)
                ?: sequenceOf(label).plus(aliases.asSequence())
                    .mapNotNull { candidate -> byLabel[candidate.trim().lowercase(Locale.ROOT)]?.firstOrNull() }
                    .firstOrNull()
            if (resolved == null) {
                missing += label.ifBlank { packageName ?: "Unknown app" }
            }
            return resolved
        }

        fun parseItem(value: JSONObject): LauncherWorkspaceItem? =
            when (value.optString("type", "app")) {
                "spacer" -> LauncherWorkspaceItem(
                    id = value.optString("id").ifBlank { "spacer" },
                    isSpacer = true,
                )
                "folder" -> {
                    val children = value.optJSONArray("apps") ?: JSONArray()
                    val apps = (0 until children.length()).mapNotNull { index ->
                        resolveApp(children.optJSONObject(index) ?: return@mapNotNull null)
                    }
                    if (apps.isEmpty()) null else LauncherWorkspaceItem(
                        id = value.optString("id").ifBlank { "folder:${value.optString("label")}" },
                        folder = LauncherFolderEntry(
                            id = value.optString("id").ifBlank { "folder:${value.optString("label")}" },
                            label = value.optString("label", "Folder"),
                            apps = apps,
                        ),
                    )
                }
                else -> resolveApp(value)?.let { app ->
                    LauncherWorkspaceItem(id = "app:${app.packageName}", app = app)
                }
            }

        val encodedPages = root.optJSONArray("pages") ?: JSONArray()
        val requestedCount = (targetPageCount ?: root.optInt("pageCount", encodedPages.length().coerceAtLeast(1)))
            .coerceIn(1, 7)
        val pages = List(requestedCount) { pageIndex ->
            val items = encodedPages.optJSONArray(pageIndex) ?: JSONArray()
            (0 until items.length()).mapNotNull { index ->
                parseItem(items.optJSONObject(index) ?: return@mapNotNull null)
            }
        }
        val dockJson = root.optJSONArray("dock") ?: JSONArray()
        val dock = (0 until dockJson.length()).mapNotNull { index ->
            parseItem(dockJson.optJSONObject(index) ?: return@mapNotNull null)
        }.filterNot { it.isSpacer }

        return LauncherLayoutRestoreResult(
            layout = LauncherLayoutSnapshot(
                pageCount = requestedCount,
                homePageIndex = root.optInt("homePageIndex", 1).coerceIn(0, requestedCount - 1),
                pages = pages,
                columns = root.optInt("columns", DEFAULT_COLUMNS).coerceIn(MIN_COLUMNS, MAX_COLUMNS),
                dockItems = dock,
            ),
            missingApps = missing.toList(),
        )
    }

    fun save(context: Context, layout: LauncherLayoutSnapshot) {
        context.getSharedPreferences("config", Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY, encode(layout))
            .apply()
    }

    fun readRaw(context: Context): String? =
        context.getSharedPreferences("config", Context.MODE_PRIVATE)
            .getString(PREF_KEY, null)

    private fun encodeItem(item: LauncherWorkspaceItem): JSONObject {
        if (item.isSpacer) {
            return JSONObject().put("type", "spacer").put("id", item.id)
        }
        val folder = item.folder
        if (folder != null) {
            return JSONObject().apply {
                put("type", "folder")
                put("id", folder.id)
                put("label", folder.label)
                put("apps", JSONArray().apply { folder.apps.forEach { put(encodeApp(it)) } })
            }
        }
        return encodeApp(requireNotNull(item.app)).put("type", "app")
    }

    private fun encodeApp(app: LaunchableAppEntry): JSONObject = JSONObject().apply {
        put("packageName", app.packageName)
        put("activityName", app.activityName)
        put("label", app.label)
    }
}
