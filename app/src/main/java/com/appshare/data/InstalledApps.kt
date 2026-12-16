package com.appshare.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class AppItem(
    val packageName: String,
    val label: String,
    val versionName: String,
    val isSystem: Boolean,
    val hasSplits: Boolean,
    val sizeBytes: Long,
    val icon: ImageBitmap?
)

object InstalledApps {
    suspend fun load(context: Context): List<AppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val result = ArrayList<AppItem>(256)
        val infos = try {
            pm.getInstalledApplications(0)
        } catch (_: Exception) {
            emptyList()
        }
        for (ai in infos) {
            try {
                val pkgInfo = pm.getPackageInfo(ai.packageName, 0)
                val splits = ai.splitSourceDirs?.toList() ?: emptyList()
                var size = File(ai.sourceDir).length()
                for (s in splits) size += File(s).length()
                var icon: ImageBitmap? = null
                try {
                    val drawable = ai.loadIcon(pm)
                    icon = drawable.toBitmap(96, 96, Bitmap.Config.ARGB_8888).asImageBitmap()
                } catch (_: Exception) {
                }
                result.add(
                    AppItem(
                        packageName = ai.packageName,
                        label = ai.loadLabel(pm).toString(),
                        versionName = pkgInfo.versionName ?: "",
                        isSystem = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
                        hasSplits = splits.isNotEmpty(),
                        sizeBytes = size,
                        icon = icon
                    )
                )
            } catch (_: Exception) {
            }
        }
        result.sortBy { it.label.lowercase() }
        result
    }
}
