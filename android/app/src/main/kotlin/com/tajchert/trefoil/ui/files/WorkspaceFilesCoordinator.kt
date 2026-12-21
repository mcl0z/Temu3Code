package com.tajchert.trefoil.ui.files

import com.tajchert.trefoil.core.model.TrefoilClient
import com.tajchert.trefoil.downloads.InlineImageLoader
import kotlinx.coroutines.CoroutineScope

/**
 * 为指定机器、对话和工作区根目录创建 [WorkspaceFilesController]。
 * 每个控制器拥有独立的图片加载器，确保已解码预览随浏览会话释放，不会残留过期缓存。
 */
class WorkspaceFilesCoordinator(private val scope: CoroutineScope, private val client: TrefoilClient) {
    internal fun open(environmentId: String, threadId: String, cwd: String): WorkspaceFilesController =
        WorkspaceFilesController(scope, client, InlineImageLoader(client), environmentId, threadId, cwd)
}
