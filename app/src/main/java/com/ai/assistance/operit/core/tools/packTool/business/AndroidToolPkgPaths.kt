package com.ai.assistance.operit.core.tools.packTool.business

import android.content.Context
import android.os.Environment
import com.ai.assistance.operit.util.files.OperitPaths
import java.io.File

/** 导出方、图片加载方共享挂载点；调用方从已注册的容器取得归属。 */
internal fun toolPkgBusinessPaths(context: Context, owner: String) = ToolPkgBusinessPaths(
    owner = owner,
    data = File(context.filesDir, "toolpkg-v2"),
    shared = Environment.getExternalStorageDirectory(),
    workspaces = OperitPaths.workspaceDir(),
    outputs = OperitPaths.exportsDir(),
    resources = File(OperitPaths.cleanOnExitInternalDir(context), "toolpkg-v2"),
)
